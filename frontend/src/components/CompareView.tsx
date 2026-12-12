import {
  Bar,
  BarChart,
  CartesianGrid,
  Cell,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import type { AlgorithmKey, CompareResponse, JoinHit } from '../types';
import { fmtInt, fmtMs, fmtPct } from '../utils/format';
import { HitList } from './HitList';

interface CompareViewProps {
  data: CompareResponse;
  hasStoredTokens: boolean;
  onUseAsQuery: (hit: JoinHit) => void;
  onInspectColumn: (columnId: string) => void;
}

const ALGO_COLOR: Record<AlgorithmKey, string> = {
  mergeopt: '#1e3a5f',
  mergelist: '#64748b',
  lucene: '#94a3b8',
};

const ALGO_LABEL: Record<AlgorithmKey, string> = {
  mergeopt: 'MergeOpt',
  mergelist: 'MergeList',
  lucene: 'Lucene',
};

export function CompareView({
  data,
  hasStoredTokens,
  onUseAsQuery,
  onInspectColumn,
}: CompareViewProps) {
  const { summary, runs, hits } = data;
  const fastestKey = runs.reduce((best, cur) =>
    cur.stats.elapsedMillis < best.stats.elapsedMillis ? cur : best
  ).key;

  const latencyChartData = runs.map((run) => ({
    name: ALGO_LABEL[run.key],
    key: run.key,
    ms: Number(run.stats.elapsedMillis.toFixed(3)),
  }));

  const postingsChartData = runs.map((run) => ({
    name: ALGO_LABEL[run.key],
    key: run.key,
    postings: run.stats.postingsRead,
  }));

  return (
    <div className="space-y-4">
      {/* Compact verification summary */}
      <div className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-gray-200 bg-gray-50 px-3.5 py-2.5 text-xs">
        <div className="flex flex-wrap items-center gap-x-5 gap-y-1">
          <span>
            <strong className="text-gray-700">Correttezza:</strong>{' '}
            <span
              className={
                summary.exactMatchOptVsList ? 'font-medium text-green-800' : 'font-medium text-red-700'
              }
            >
              {summary.exactMatchOptVsList
                ? 'Exact match MergeOpt = MergeList'
                : 'Differenza tra MergeOpt e MergeList'}
            </span>
            {!summary.luceneBaselineOnly && summary.exactMatchOptVsLucene && (
              <span className="font-medium text-green-800"> = Lucene</span>
            )}
          </span>
          <span>
            <strong className="text-gray-700">Pruning MergeOpt:</strong>{' '}
            <span className="tabular-nums font-mono text-gray-900">
              {summary.postingsSaved > 0
                ? `-${fmtPct(summary.postingsSavedRatio, 1)} (${fmtInt(summary.postingsSaved)} postings risparmiati)`
                : '0% (nessuna lista tagliata su questa query)'}
            </span>
          </span>
        </div>

        {summary.luceneBaselineOnly && (
          <span className="text-[11px] text-gray-500">
            Nota: Lucene esegue con tie-break docid senza --same-type
          </span>
        )}
      </div>

      {/* Benchmark comparison table */}
      <div className="overflow-hidden rounded-md border border-gray-200 bg-white">
        <table className="w-full border-collapse text-left text-xs">
          <thead>
            <tr className="border-b border-gray-200 bg-gray-50 text-[11px] font-semibold uppercase tracking-wide text-gray-500">
              <th className="px-3 py-2">Algoritmo</th>
              <th className="px-3 py-2">Configurazione</th>
              <th className="px-3 py-2 text-right">Latenza</th>
              <th className="px-3 py-2 text-right">µs</th>
              <th className="px-3 py-2 text-right">Postings letti</th>
              <th className="px-3 py-2 text-right">Candidati</th>
              <th className="px-3 py-2">Note</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-gray-100">
            {runs.map((run) => {
              const isFastest = run.key === fastestKey;
              return (
                <tr key={run.key} className={isFastest ? 'bg-gray-50/70' : ''}>
                  <td className="px-3 py-2 font-medium text-gray-900">
                    <span
                      className="mr-2 inline-block h-2 w-2 rounded-sm"
                      style={{ backgroundColor: ALGO_COLOR[run.key] }}
                    />
                    {ALGO_LABEL[run.key]}
                  </td>
                  <td className="px-3 py-2 font-mono text-gray-600">{run.name}</td>
                  <td className="tabular-nums px-3 py-2 text-right font-mono font-semibold text-gray-900">
                    {fmtMs(run.stats.elapsedMillis)}
                  </td>
                  <td className="tabular-nums px-3 py-2 text-right font-mono text-gray-500">
                    {fmtInt(run.stats.elapsedMicros)}
                  </td>
                  <td className="tabular-nums px-3 py-2 text-right font-mono text-gray-900">
                    {fmtInt(run.stats.postingsRead)}
                  </td>
                  <td className="tabular-nums px-3 py-2 text-right font-mono text-gray-600">
                    {fmtInt(run.stats.candidates)}
                  </td>
                  <td className="px-3 py-2 text-[11px] text-gray-500">
                    {isFastest && <span className="font-medium text-gray-800">più veloce</span>}
                    {isFastest && run.baselineOnly && ' · '}
                    {run.baselineOnly && 'baseline docid'}
                    {!isFastest && !run.baselineOnly && '—'}
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>

      {/* Minimal flat charts */}
      <div className="grid grid-cols-1 gap-4 lg:grid-cols-2">
        <div className="rounded-md border border-gray-200 bg-white p-4">
          <div className="mb-3 text-xs font-semibold text-gray-700">Latenza (ms)</div>
          <div className="h-48 w-full">
            <ResponsiveContainer width="100%" height="100%">
              <BarChart data={latencyChartData} margin={{ top: 8, right: 12, left: 0, bottom: 0 }}>
                <CartesianGrid strokeDasharray="2 2" vertical={false} stroke="#e5e7eb" />
                <XAxis
                  dataKey="name"
                  tick={{ fill: '#374151', fontSize: 11 }}
                  axisLine={{ stroke: '#d1d5db' }}
                  tickLine={false}
                />
                <YAxis
                  tick={{ fill: '#6b7280', fontSize: 11 }}
                  axisLine={false}
                  tickLine={false}
                  width={46}
                />
                <Tooltip
                  cursor={{ fill: '#f3f4f6' }}
                  formatter={(value: number) => [fmtMs(value), 'Latenza']}
                  contentStyle={{
                    borderRadius: '4px',
                    border: '1px solid #d1d5db',
                    fontSize: '12px',
                  }}
                />
                <Bar dataKey="ms" radius={[2, 2, 0, 0]} maxBarSize={52}>
                  {latencyChartData.map((entry) => (
                    <Cell key={entry.key} fill={ALGO_COLOR[entry.key]} />
                  ))}
                </Bar>
              </BarChart>
            </ResponsiveContainer>
          </div>
        </div>

        <div className="rounded-md border border-gray-200 bg-white p-4">
          <div className="mb-3 text-xs font-semibold text-gray-700">Postings letti</div>
          <div className="h-48 w-full">
            <ResponsiveContainer width="100%" height="100%">
              <BarChart data={postingsChartData} margin={{ top: 8, right: 12, left: 8, bottom: 0 }}>
                <CartesianGrid strokeDasharray="2 2" vertical={false} stroke="#e5e7eb" />
                <XAxis
                  dataKey="name"
                  tick={{ fill: '#374151', fontSize: 11 }}
                  axisLine={{ stroke: '#d1d5db' }}
                  tickLine={false}
                />
                <YAxis
                  tick={{ fill: '#6b7280', fontSize: 11 }}
                  axisLine={false}
                  tickLine={false}
                  tickFormatter={(v: number) => fmtInt(v)}
                  width={54}
                />
                <Tooltip
                  cursor={{ fill: '#f3f4f6' }}
                  formatter={(value: number) => [fmtInt(value), 'Postings']}
                  contentStyle={{
                    borderRadius: '4px',
                    border: '1px solid #d1d5db',
                    fontSize: '12px',
                  }}
                />
                <Bar dataKey="postings" radius={[2, 2, 0, 0]} maxBarSize={52}>
                  {postingsChartData.map((entry) => (
                    <Cell key={entry.key} fill={ALGO_COLOR[entry.key]} />
                  ))}
                </Bar>
              </BarChart>
            </ResponsiveContainer>
          </div>
        </div>
      </div>

      <HitList
        hits={hits}
        hasStoredTokens={hasStoredTokens}
        onUseAsQuery={onUseAsQuery}
        onInspectColumn={onInspectColumn}
      />
    </div>
  );
}
