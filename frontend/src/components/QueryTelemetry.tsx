import { useMemo, useState } from 'react';
import type { QueryPayload } from '../types';
import { docFreqClass, fmtInt } from '../utils/format';

interface QueryTelemetryProps {
  query: QueryPayload;
  totalColumns: number;
}

export function QueryTelemetry({ query, totalColumns }: QueryTelemetryProps) {
  const [sortByFreq, setSortByFreq] = useState<'asc' | 'desc'>('asc');
  const [expanded, setExpanded] = useState(false);

  const sortedTokens = useMemo(() => {
    const copy = [...query.tokenStats];
    copy.sort((a, b) => (sortByFreq === 'asc' ? a.docFreq - b.docFreq : b.docFreq - a.docFreq));
    return copy;
  }, [query.tokenStats, sortByFreq]);

  const visibleTokens = expanded ? sortedTokens : sortedTokens.slice(0, 20);
  const droppedRaw = Math.max(0, query.rawCount - query.tokenCount);

  return (
    <div className="rounded-md border border-gray-200 bg-gray-50/70 px-3.5 py-2.5 text-xs">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-gray-700">
          <span>
            <strong>Q</strong> ({fmtInt(query.tokenCount)} token,{' '}
            <span className="font-mono">{query.columnType}</span>)
          </span>
          {query.columnId && (
            <span className="font-mono text-gray-600">
              da {query.displayId}
              {query.header ? ` [${query.header}]` : ''}
            </span>
          )}
          {droppedRaw > 0 && (
            <span className="text-gray-500">
              ({droppedRaw} duplicati/nulli filtrati)
            </span>
          )}
        </div>

        {sortedTokens.length > 1 && (
          <button
            type="button"
            onClick={() => setSortByFreq((prev) => (prev === 'asc' ? 'desc' : 'asc'))}
            className="font-mono text-[11px] text-gray-600 hover:text-gray-900 hover:underline"
          >
            ordina: docFreq {sortByFreq === 'asc' ? '↑' : '↓'}
          </button>
        )}
      </div>

      {sortedTokens.length > 0 ? (
        <div className="mt-2 flex flex-wrap items-center gap-1.5 font-mono text-[11px]">
          {visibleTokens.map((t) => (
            <span
              key={t.token}
              className={`inline-flex items-center gap-1 rounded border px-1.5 py-0.5 ${docFreqClass(
                t.docFreq,
                totalColumns
              )}`}
              title={`docFreq("${t.token}") = ${fmtInt(t.docFreq)}`}
            >
              <span className="max-w-[180px] truncate">{t.token}</span>
              <span className="tabular-nums text-[10px] text-gray-400">
                ({fmtInt(t.docFreq)})
              </span>
            </span>
          ))}
          {sortedTokens.length > 20 && (
            <button
              type="button"
              onClick={() => setExpanded((e) => !e)}
              className="px-1 text-blue-700 hover:underline"
            >
              {expanded ? 'meno' : `+${sortedTokens.length - 20} altri`}
            </button>
          )}
        </div>
      ) : (
        <p className="mt-1.5 text-gray-500">Nessun token valido dopo la normalizzazione.</p>
      )}
    </div>
  );
}
