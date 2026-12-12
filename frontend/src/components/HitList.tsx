import { Fragment, useState } from 'react';
import type { JoinHit } from '../types';
import { fmtInt, fmtPct, typeLabelClass } from '../utils/format';

interface HitListProps {
  hits: JoinHit[];
  hasStoredTokens: boolean;
  onUseAsQuery: (hit: JoinHit) => void;
  onInspectColumn: (columnId: string) => void;
}

export function HitList({
  hits,
  hasStoredTokens,
  onUseAsQuery,
  onInspectColumn,
}: HitListProps) {
  const [expandedIds, setExpandedIds] = useState<Record<string, boolean>>({});

  const toggleExpand = (id: string) => {
    setExpandedIds((prev) => ({ ...prev, [id]: !prev[id] }));
  };

  if (hits.length === 0) {
    return (
      <div className="rounded-md border border-gray-200 bg-white px-4 py-10 text-center text-sm text-gray-500">
        Nessuna colonna joinabile trovata per questa query.
      </div>
    );
  }

  return (
    <div className="overflow-hidden rounded-md border border-gray-200 bg-white">
      <div className="overflow-x-auto">
        <table className="w-full border-collapse text-left text-xs">
          <thead>
            <tr className="border-b border-gray-200 bg-gray-50 text-[11px] font-semibold uppercase tracking-wide text-gray-500">
              <th className="w-10 px-3 py-2.5 text-right">#</th>
              <th className="px-3 py-2.5">Colonna</th>
              <th className="px-3 py-2.5">Header</th>
              <th className="w-20 px-3 py-2.5">Tipo</th>
              <th className="w-24 px-3 py-2.5 text-right">Overlap</th>
              <th className="w-16 px-3 py-2.5 text-right">|X|</th>
              <th className="w-24 px-3 py-2.5 text-right">Contain</th>
              <th className="w-24 px-3 py-2.5 text-right">Jaccard</th>
              <th className="w-36 px-3 py-2.5 text-right">Azioni</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-gray-100">
            {hits.map((hit) => {
              const isExpanded = Boolean(expandedIds[hit.columnId]);
              const matched = hit.matchedTokens ?? [];
              const extra = hit.extraTokens ?? [];
              const siblings = hit.siblingHeaders ?? [];

              return (
                <Fragment key={hit.columnId}>
                  <tr
                    onClick={() => toggleExpand(hit.columnId)}
                    className={`cursor-pointer transition-colors ${
                      isExpanded ? 'bg-blue-50/40' : 'hover:bg-gray-50'
                    }`}
                  >
                    <td className="tabular-nums px-3 py-2.5 text-right font-mono text-gray-500">
                      {hit.rank}
                    </td>
                    <td className="max-w-[280px] px-3 py-2.5">
                      <div className="flex items-center gap-1.5">
                        <span className="select-none font-mono text-[10px] text-gray-400">
                          {isExpanded ? '▾' : '▸'}
                        </span>
                        <span
                          className="truncate font-mono font-medium text-gray-900"
                          title={hit.columnId}
                        >
                          {hit.displayId}
                        </span>
                      </div>
                      {hit.context && hit.context !== hit.displayId && (
                        <div className="truncate pl-3.5 text-[11px] text-gray-500">
                          {hit.context}
                        </div>
                      )}
                    </td>
                    <td className="max-w-[180px] truncate px-3 py-2.5 font-medium text-gray-800">
                      {hit.header || <span className="font-normal text-gray-400">—</span>}
                    </td>
                    <td className="px-3 py-2.5">
                      {hit.columnType && (
                        <span
                          className={`inline-block rounded border px-1.5 py-0.5 font-mono text-[10px] ${typeLabelClass(
                            hit.columnType
                          )}`}
                        >
                          {hit.columnType}
                        </span>
                      )}
                    </td>
                    <td className="tabular-nums px-3 py-2.5 text-right font-mono font-semibold text-gray-900">
                      {fmtInt(hit.overlap)}
                      <span className="font-normal text-gray-400">/{fmtInt(hit.querySize)}</span>
                    </td>
                    <td className="tabular-nums px-3 py-2.5 text-right font-mono text-gray-600">
                      {fmtInt(hit.columnSize)}
                    </td>
                    <td className="tabular-nums px-3 py-2.5 text-right font-mono text-gray-800">
                      {fmtPct(hit.containment, 1)}
                    </td>
                    <td className="tabular-nums px-3 py-2.5 text-right font-mono text-gray-700">
                      {fmtPct(hit.jaccard, 1)}
                    </td>
                    <td
                      className="px-3 py-2.5 text-right"
                      onClick={(e) => e.stopPropagation()}
                    >
                      <div className="inline-flex items-center gap-1.5">
                        {hasStoredTokens && (
                          <button
                            type="button"
                            onClick={() => onUseAsQuery(hit)}
                            title="Usa questa colonna come nuova query (use)"
                            className="rounded border border-gray-300 bg-white px-2 py-1 text-[11px] font-medium text-gray-800 hover:border-gray-400 hover:bg-gray-50"
                          >
                            Usa
                          </button>
                        )}
                        <button
                          type="button"
                          onClick={() => onInspectColumn(hit.columnId)}
                          className="rounded border border-gray-200 bg-gray-50 px-2 py-1 text-[11px] text-gray-700 hover:border-gray-300 hover:bg-gray-100"
                        >
                          Tabella
                        </button>
                      </div>
                    </td>
                  </tr>

                  {isExpanded && (
                    <tr className="bg-gray-50/80">
                      <td colSpan={9} className="border-t border-gray-100 px-4 py-3">
                        <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
                          <div>
                            <div className="mb-1.5 text-[11px] font-semibold text-gray-600">
                              Valori in comune · Q ∩ X ({fmtInt(hit.overlap)})
                            </div>
                            {matched.length > 0 ? (
                              <div className="flex flex-wrap gap-1 font-mono text-[11px]">
                                {matched.map((tok) => (
                                  <span
                                    key={tok}
                                    className="rounded border border-green-200 bg-green-50 px-1.5 py-0.5 text-green-900"
                                  >
                                    {tok}
                                  </span>
                                ))}
                                {hit.overlap > matched.length && (
                                  <span className="px-1 py-0.5 text-gray-400">
                                    +{fmtInt(hit.overlap - matched.length)} altri
                                  </span>
                                )}
                              </div>
                            ) : (
                              <span className="text-gray-400">Token non memorizzati nell'indice.</span>
                            )}
                          </div>

                          <div>
                            <div className="mb-1.5 text-[11px] font-semibold text-gray-600">
                              Altri valori in X · X \ Q ({fmtInt(Math.max(0, hit.columnSize - hit.overlap))})
                            </div>
                            {extra.length > 0 ? (
                              <div className="flex flex-wrap gap-1 font-mono text-[11px]">
                                {extra.map((tok) => (
                                  <span
                                    key={tok}
                                    className="rounded border border-gray-200 bg-white px-1.5 py-0.5 text-gray-700"
                                  >
                                    {tok}
                                  </span>
                                ))}
                                {hit.columnSize - hit.overlap > extra.length && (
                                  <span className="px-1 py-0.5 text-gray-400">
                                    +{fmtInt(hit.columnSize - hit.overlap - extra.length)} altri
                                  </span>
                                )}
                              </div>
                            ) : (
                              <span className="text-gray-400">Nessun altro valore nella colonna.</span>
                            )}
                          </div>
                        </div>

                        {siblings.length > 0 && (
                          <div className="mt-3 border-t border-gray-200/70 pt-2 text-[11px] text-gray-600">
                            <span className="font-semibold">Altre colonne nella stessa tabella: </span>
                            <span className="font-mono text-gray-700">{siblings.join(', ')}</span>
                          </div>
                        )}
                      </td>
                    </tr>
                  )}
                </Fragment>
              );
            })}
          </tbody>
        </table>
      </div>
      <div className="border-t border-gray-200 bg-gray-50 px-3 py-1.5 text-[11px] text-gray-500">
        Clicca una riga per vedere i valori in comune (Q ∩ X) e le altre colonne della tabella.
      </div>
    </div>
  );
}
