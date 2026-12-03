import { useId } from 'react';
import { useQuery } from '@tanstack/react-query';
import { ArrowLeft, ArrowRight } from 'lucide-react';
import { relationsQuery } from '../services/queries';
import { groupByRelation, relationLabel } from '../okf/relations';

interface RelationsPanelProps {
  documentPath: string;
  onSelectDoc: (path: string) => void;
}

/**
 * Typed relations of the current document: those it declares, grouped by relation name, and
 * those other documents declare to it. Nothing while loading, on error or without relations.
 */
export default function RelationsPanel({ documentPath, onSelectDoc }: RelationsPanelProps) {
  const { data: relations } = useQuery(relationsQuery(documentPath));
  const id = useId();

  if (!relations || (relations.outgoing.length === 0 && relations.incoming.length === 0)) return null;

  const open = (path: string, label: string) => (
    <button
      onClick={() => onSelectDoc(path)}
      title={path}
      className="min-w-0 truncate rounded-sm px-1 py-0.5 text-left text-accent hover:bg-hover hover:text-accent-hover"
    >
      {label}
    </button>
  );

  const heading = (icon: React.ReactNode, text: string) => (
    <h3 className="mb-1 flex items-center gap-1.5 text-xs font-semibold text-muted">
      {icon} {text}
    </h3>
  );

  return (
    <div className="space-y-4 border-t border-border p-4 text-sm">
      {relations.outgoing.length > 0 && (
        <div>
          {heading(<ArrowRight className="h-3.5 w-3.5" />, `Relations (${relations.outgoing.length})`)}
          {groupByRelation(relations.outgoing).map((group, g) => (
            <div key={group.relation} role="group" aria-labelledby={`${id}-${g}`} className="mb-1.5">
              <div id={`${id}-${g}`} className="truncate px-1 text-2xs text-muted" title={group.relation}>
                {group.relation}
              </div>
              <ul>
                {group.entries.map((entry, i) => (
                  <li key={i} className="flex">
                    {entry.target ? (
                      open(entry.target, relationLabel({ path: entry.target, title: entry.title }))
                    ) : (
                      <span
                        title={`'${entry.targetText}' matches no document`}
                        className="block truncate px-1 py-0.5 text-muted line-through"
                      >
                        {entry.targetText}
                      </span>
                    )}
                  </li>
                ))}
              </ul>
            </div>
          ))}
        </div>
      )}
      {relations.incoming.length > 0 && (
        <div>
          {heading(<ArrowLeft className="h-3.5 w-3.5" />, `Related from (${relations.incoming.length})`)}
          <ul>
            {relations.incoming.map((entry, i) => (
              <li key={i} className="flex items-baseline gap-1">
                {open(entry.source, relationLabel({ path: entry.source, title: entry.title }))}
                <span className="max-w-[45%] shrink-0 truncate text-2xs text-muted" title={entry.relation}>
                  {entry.relation}
                </span>
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );
}
