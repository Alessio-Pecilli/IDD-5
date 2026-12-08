import { useEffect, useState } from 'react';
import { inspectColumn } from '../api';
import type { ColumnDetail, ColumnMeta } from '../types';
import { fmtInt, typeLabelClass } from '../utils/format';

interface ColumnDrawerProps {
  columnId: string | null;
  onClose: () => void;
  onUseColumn: (col: ColumnMeta) => void;
}

export function ColumnDrawer({ columnId, onClose, onUseColumn }: ColumnDrawerProps) {
  const [detail, setDetail] = useState<ColumnDetail | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!columnId) {
      setDetail(null);
      return;
    }
    let cancelled = false;
    setLoading(true);
    setError(null);
    inspectColumn(columnId)
      .then((res) => {
        if (!cancelled) setDetail(res);
      })
      .catch((err) => {
        if (!cancelled) setError(err instanceof Error ? err.message : 'Errore nel caricamento');
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [columnId]);

  if (!columnId) return null;

  return (
    <div className="fixed inset-0 z-50 flex justify-end bg-black/25">
      <div className="fixed inset-0" onClick={onClose} />
      <aside className="relative z-10 flex h-full w-full max-w-lg flex-col border-l border-gray-300 bg-white shadow-lg">
        <div className="flex items-start justify-between gap-3 border-b border-gray-200 px-5 py-3.5">
          <div className="min-w-0">
            <h3 className="truncate text-sm font-semibold text-gray-900">
              {detail?.header || detail?.displayId || columnId}
            </h3>
            {detail && (
              <p className="mt-0.5 truncate font-mono text-xs text-gray-500" title={detail.columnId}>
                {detail.displayId}
              </p>
            )}
          </div>
          <button
            type="button"
            onClick={onClose}
            className="rounded border border-gray-300 px-2 py-0.5 text-xs text-gray-600 hover:bg-gray-100 hover:text-gray-900"
          >
            Chiudi
          </button>
        </div>

        <div className="flex-1 space-y-5 overflow-y-auto p-5 text-xs">
          {loading && <p className="py-8 text-center text-gray-500">Caricamento...</p>}
          {error && <p className="text-red-700">{error}</p>}

          {detail && !loading && (
            <>
              <dl className="grid grid-cols-2 gap-x-4 gap-y-2 rounded border border-gray-200 bg-gray-50 p-3">
                <div>
                  <dt className="text-gray-500">Tipo</dt>
                  <dd className="mt-0.5 font-mono text-gray-900">{detail.columnType}</dd>
                </div>
                <div>
                  <dt className="text-gray-500">Valori distinti |X|</dt>
                  <dd className="tabular-nums mt-0.5 font-mono text-gray-900">
                    {fmtInt(detail.size)}
                  </dd>
                </div>
                <div className="col-span-2 border-t border-gray-200 pt-2">
                  <dt className="text-gray-500">Contesto / tabella</dt>
                  <dd className="mt-0.5 break-all font-mono text-[11px] text-gray-800">
                    {detail.context || detail.tableId}
                  </dd>
                </div>
              </dl>

              <div>
                <h4 className="mb-2 font-semibold text-gray-700">
                  Colonne della tabella ({detail.siblingColumns.length})
                </h4>
                <div className="overflow-hidden rounded border border-gray-200">
                  <table className="w-full border-collapse text-left text-xs">
                    <thead>
                      <tr className="border-b border-gray-200 bg-gray-50 text-[11px] text-gray-500">
                        <th className="px-2.5 py-1.5 font-medium">#</th>
                        <th className="px-2.5 py-1.5 font-medium">Header</th>
                        <th className="px-2.5 py-1.5 font-medium">Tipo</th>
                        <th className="px-2.5 py-1.5 text-right font-medium">|X|</th>
                        <th className="px-2.5 py-1.5 text-right font-medium" />
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-gray-100">
                      {detail.siblingColumns.map((col) => {
                        const isCurrent = col.columnId === detail.columnId;
                        return (
                          <tr key={col.columnId} className={isCurrent ? 'bg-blue-50/50' : ''}>
                            <td className="px-2.5 py-1.5 font-mono text-gray-500">
                              {col.columnIndex}
                            </td>
                            <td className="max-w-[160px] truncate px-2.5 py-1.5 font-medium text-gray-900">
                              {col.header || '—'}
                            </td>
                            <td className="px-2.5 py-1.5">
                              <span
                                className={`inline-block rounded border px-1 py-0.2 font-mono text-[10px] ${typeLabelClass(
                                  col.columnType
                                )}`}
                              >
                                {col.columnType}
                              </span>
                            </td>
                            <td className="tabular-nums px-2.5 py-1.5 text-right font-mono text-gray-600">
                              {fmtInt(col.size)}
                            </td>
                            <td className="px-2.5 py-1.5 text-right">
                              {detail.hasStoredTokens && (
                                <button
                                  type="button"
                                  onClick={() => {
                                    onUseColumn(col);
                                    onClose();
                                  }}
                                  className="text-blue-700 hover:underline"
                                >
                                  Usa
                                </button>
                              )}
                            </td>
                          </tr>
                        );
                      })}
                    </tbody>
                  </table>
                </div>
              </div>

              <div>
                <h4 className="mb-2 font-semibold text-gray-700">
                  Token memorizzati ({fmtInt(detail.tokens.length)}
                  {detail.size > detail.tokens.length ? ` di ${fmtInt(detail.size)}` : ''})
                </h4>
                {detail.hasStoredTokens ? (
                  <div className="flex max-h-72 flex-wrap gap-1 overflow-y-auto rounded border border-gray-200 bg-gray-50 p-2.5 font-mono text-[11px]">
                    {detail.tokens.map((t) => (
                      <span
                        key={t}
                        className="rounded border border-gray-200 bg-white px-1.5 py-0.5 text-gray-800"
                      >
                        {t}
                      </span>
                    ))}
                  </div>
                ) : (
                  <p className="text-gray-500">Token non memorizzati (--no-tokens).</p>
                )}
              </div>
            </>
          )}
        </div>

        {detail && detail.hasStoredTokens && (
          <div className="border-t border-gray-200 bg-gray-50 px-5 py-3">
            <button
              type="button"
              onClick={() => {
                onUseColumn(detail);
                onClose();
              }}
              className="w-full rounded bg-gray-900 px-3 py-2 text-xs font-medium text-white hover:bg-gray-800"
            >
              Usa questa colonna come nuova query
            </button>
          </div>
        )}
      </aside>
    </div>
  );
}
