<#
.SYNOPSIS
  Brings up kb-server and kb-explorer with Docker Compose and checks that they work end to end.

.DESCRIPTION
  1. docker compose up -d --build, with the repository and ports given here
  2. MCP over HTTP: initialize, then tools/list; the knowledge tools are listed
  3. kb-explorer: the app is served, and its /api proxy lists and reads a document of the repository
  4. docker compose down (unless -KeepRunning)
  Exit code 0 = every check passed.

.EXAMPLE
  ./scripts/compose-smoke-test.ps1
  ./scripts/compose-smoke-test.ps1 -RepoName handbook -RepoPath ../handbook -ServerPort 18091 -UiPort 18097
#>
param(
    [string]$RepoName = 'sample',
    [string]$RepoPath = './examples/sample-knowledge',
    [int]$ServerPort = 8091,
    [int]$UiPort = 8097,
    [int]$TimeoutSeconds = 180,
    [switch]$KeepRunning
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$failures = New-Object System.Collections.Generic.List[string]

function Check([string]$name, [bool]$ok, [string]$detail = '') {
    if ($ok) { Write-Host "PASS  $name" -ForegroundColor Green }
    else { Write-Host "FAIL  $name  $detail" -ForegroundColor Red; $failures.Add($name) }
}

# The body of a JSON-RPC answer, whether sent as plain JSON or as a server-sent event
function Read-JsonRpc($response) {
    $text = [string]$response.Content
    if ($response.Headers['Content-Type'] -match 'text/event-stream') {
        $data = ($text -split "`n" | Where-Object { $_ -like 'data:*' } | ForEach-Object { $_.Substring(5).Trim() }) -join ''
        return $data | ConvertFrom-Json
    }
    return $text | ConvertFrom-Json
}

$env:KB_REPO_NAME = $RepoName
$env:KB_REPO_PATH = $RepoPath
$env:SERVER_PORT = "$ServerPort"
$env:UI_PORT = "$UiPort"
$env:EMBEDDINGS_ENABLED = 'false'   # deterministic, no Ollama needed

Push-Location $root
try {
    Write-Host "Starting the stack (repository '$RepoName' from $RepoPath, ports $ServerPort / $UiPort)…"
    docker compose up -d --build
    if ($LASTEXITCODE -ne 0) { throw 'docker compose up failed' }

    $server = "http://localhost:$ServerPort"
    $ui = "http://localhost:$UiPort"
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    $ready = $false
    while ((Get-Date) -lt $deadline -and -not $ready) {
        try {
            $health = Invoke-RestMethod "$server/api/kb/health" -TimeoutSec 5
            $ready = $health.documentCount -gt 0
        } catch { }
        if (-not $ready) { Start-Sleep -Seconds 2 }
    }
    Check 'kb-server is up and has indexed documents' $ready "no healthy answer from $server within $TimeoutSeconds s"
    if (-not $ready) { docker compose logs --tail 50 kb-server; exit 1 }

    # --- MCP over HTTP ---
    $headers = @{ 'Accept' = 'application/json, text/event-stream'; 'Content-Type' = 'application/json' }
    $init = @{
        jsonrpc = '2.0'; id = 1; method = 'initialize'
        params = @{ protocolVersion = '2025-06-18'; capabilities = @{}; clientInfo = @{ name = 'smoke-test'; version = '1.0' } }
    } | ConvertTo-Json -Depth 5
    $initResponse = Invoke-WebRequest "$server/mcp" -Method Post -Headers $headers -Body $init -UseBasicParsing
    $initResult = Read-JsonRpc $initResponse
    Check 'MCP initialize answers with server info' ($null -ne $initResult.result.serverInfo) ($initResponse.Content)

    $session = $initResponse.Headers['Mcp-Session-Id']
    if ($session) { $headers['Mcp-Session-Id'] = "$session" }
    $notify = @{ jsonrpc = '2.0'; method = 'notifications/initialized' } | ConvertTo-Json
    Invoke-WebRequest "$server/mcp" -Method Post -Headers $headers -Body $notify -UseBasicParsing | Out-Null

    $list = @{ jsonrpc = '2.0'; id = 2; method = 'tools/list'; params = @{} } | ConvertTo-Json -Depth 3
    $tools = (Read-JsonRpc (Invoke-WebRequest "$server/mcp" -Method Post -Headers $headers -Body $list -UseBasicParsing)).result.tools.name
    Write-Host "      tools: $($tools -join ', ')"
    foreach ($t in 'searchKnowledgeBase', 'readKnowledgeBase', 'getKnowledgeBaseOverview') {
        Check "tools/list contains $t" ($tools -contains $t)
    }
    Check 'tools/list contains no searchOrders' (-not ($tools -contains 'searchOrders'))

    # --- kb-explorer and its proxy ---
    $page = Invoke-WebRequest "$ui/" -UseBasicParsing
    Check 'kb-explorer serves the app' ($page.Content -match '<title>KB Explorer</title>')

    # Assign first: Windows PowerShell passes a JSON array down the pipeline as one object
    $repos = Invoke-RestMethod "$ui/api/kb/repositories"
    Check "the configured repository '$RepoName' is available" ([bool]($repos | ForEach-Object { $_ } | Where-Object { $_.name -eq $RepoName -and $_.available }))

    $all = Invoke-RestMethod "$ui/api/kb/documents?repository=$RepoName"
    $docs = @($all | ForEach-Object { $_ } | Where-Object { $_.concept })
    Check "the proxy lists documents of '$RepoName'" ($docs.Count -gt 0 -and ($docs | ForEach-Object { $_.path -like "$RepoName/*" }) -notcontains $false)
    if ($docs.Count -gt 0) {
        $path = $docs[0].path
        $read = Invoke-RestMethod "$ui/api/kb/documents/read?path=$([uri]::EscapeDataString($path))"
        Check "the proxy reads $path" ($read.content.Length -gt 0)
    }
} finally {
    if (-not $KeepRunning) { docker compose down | Out-Null }
    Pop-Location
}

if ($failures.Count -gt 0) {
    Write-Host "$($failures.Count) check(s) failed" -ForegroundColor Red
    exit 1
}
Write-Host 'All checks passed' -ForegroundColor Green
exit 0
