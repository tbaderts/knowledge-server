package demo;

class Tools {
    @Tool(name = "alpha", description = "first")
    String alpha(String query, Integer limit) { return query; }

    @Tool(
        name = "beta", description = "second")
    String beta() { return ""; }
}
