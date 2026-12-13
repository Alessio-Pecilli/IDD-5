import { useCallback, useEffect, useRef, useState } from 'react';
import { executeCompare, executeSearch, fetchInfo } from './api';
import { ChainBreadcrumb } from './components/ChainBreadcrumb';
import { ColumnDrawer } from './components/ColumnDrawer';
import { CompareView } from './components/CompareView';
import { HeaderBar } from './components/HeaderBar';
import { HitList } from './components/HitList';
import { QueryPanel } from './components/QueryPanel';
import { QueryTelemetry } from './components/QueryTelemetry';
import { QUERY_PRESETS } from './presets';
import type {
  AlgorithmKey,
  ChainStep,
  ColumnMeta,
  CompareResponse,
  IndexInfo,
  InputMode,
  JoinHit,
  NormalizerKey,
  SearchRequestBody,
  SearchResponse,
  TieBreakerKey,
  ViewMode,
} from './types';
import { fmtInt, fmtMs } from './utils/format';

export function App() {
  const [info, setInfo] = useState<IndexInfo | null>(null);
  const [connected, setConnected] = useState(false);
  const [loadingInfo, setLoadingInfo] = useState(true);

  const [viewMode, setViewMode] = useState<ViewMode>('search');
  const [inputMode, setInputMode] = useState<InputMode>('values');

  const [values, setValues] = useState<string[]>(QUERY_PRESETS[0].values);
  const [selectedColumn, setSelectedColumn] = useState<ColumnMeta | null>(null);

  const [algorithm, setAlgorithm] = useState<AlgorithmKey>('mergeopt');
  const [k, setK] = useState<number>(10);
  const [tieBreaker, setTieBreaker] = useState<TieBreakerKey>('size');
  const [sameType, setSameType] = useState<boolean>(false);
  const [normalizer, setNormalizer] = useState<NormalizerKey>('standard');

  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [searchResult, setSearchResult] = useState<SearchResponse | null>(null);
  const [compareResult, setCompareResult] = useState<CompareResponse | null>(null);

  const [chain, setChain] = useState<ChainStep[]>([]);
  const [inspectedColumnId, setInspectedColumnId] = useState<string | null>(null);

  const lastQueryRef = useRef<{ values?: string[]; columnId?: string | null } | null>(null);
  const initialRunDone = useRef(false);

  const runRequest = useCallback(
    async (
      targetMode: ViewMode,
      queryTarget: { values?: string[]; columnId?: string | null },
      opts?: {
        algorithm?: AlgorithmKey;
        k?: number;
        tieBreaker?: TieBreakerKey;
        sameType?: boolean;
        normalizer?: NormalizerKey;
        pushChain?: ChainStep;
        resetChain?: ChainStep;
      }
    ) => {
      const algo = opts?.algorithm ?? algorithm;
      const topK = opts?.k ?? k;
      const tb = opts?.tieBreaker ?? tieBreaker;
      const st = opts?.sameType ?? sameType;
      const norm = opts?.normalizer ?? normalizer;

      const body: SearchRequestBody = {
        values: queryTarget.columnId ? undefined : queryTarget.values ?? [],
        columnId: queryTarget.columnId ?? null,
        k: topK,
        algorithm: algo,
        tieBreaker: algo === 'lucene' && targetMode === 'search' ? 'docid' : tb,
        sameType: algo === 'lucene' && targetMode === 'search' ? false : st,
        normalizer: norm,
      };

      setLoading(true);
      setError(null);
      lastQueryRef.current = queryTarget;

      try {
        if (targetMode === 'compare') {
          const res = await executeCompare(body);
          setCompareResult(res);
          setSearchResult(null);
        } else {
          const res = await executeSearch(body);
          setSearchResult(res);
          setCompareResult(null);
        }

        if (opts?.resetChain) {
          setChain([opts.resetChain]);
        } else if (opts?.pushChain) {
          setChain((prev) => [...prev, opts.pushChain!]);
        }
      } catch (err) {
        setError(err instanceof Error ? err.message : 'Errore durante la ricerca');
      } finally {
        setLoading(false);
      }
    },
    [algorithm, k, tieBreaker, sameType, normalizer]
  );

  const loadInfo = useCallback(async () => {
    setLoadingInfo(true);
    try {
      const data = await fetchInfo();
      setInfo(data);
      setConnected(true);
      setNormalizer(data.defaultNormalizer);
      if (!initialRunDone.current) {
        initialRunDone.current = true;
        const initVals = QUERY_PRESETS[0].values;
        await runRequest(
          'search',
          { values: initVals, columnId: null },
          {
            normalizer: data.defaultNormalizer,
            resetChain: {
              id: `init-${Date.now()}`,
              label: `Valori (${initVals.length})`,
              request: { values: initVals },
            },
          }
        );
      }
    } catch {
      setConnected(false);
    } finally {
      setLoadingInfo(false);
    }
  }, [runRequest]);

  useEffect(() => {
    void loadInfo();
  }, [loadInfo]);

  const handleViewModeChange = (nextMode: ViewMode) => {
    setViewMode(nextMode);
    if (lastQueryRef.current && connected) {
      void runRequest(nextMode, lastQueryRef.current);
    }
  };

  const handlePanelRun = (override?: {
    values?: string[];
    columnId?: string | null;
    mode?: ViewMode;
  }) => {
    const targetMode = override?.mode ?? viewMode;
    if (override?.mode && override.mode !== viewMode) {
      setViewMode(override.mode);
    }

    const colId =
      override && 'columnId' in override
        ? override.columnId
        : inputMode === 'column' || inputMode === 'sample'
          ? selectedColumn?.columnId ?? null
          : null;
    const vals = override?.values ?? values;

    const rootStep: ChainStep = colId
      ? {
          id: `col-${colId}-${Date.now()}`,
          label: selectedColumn?.displayId ?? colId,
          sublabel: selectedColumn?.header || undefined,
          columnMeta: selectedColumn ?? undefined,
          request: { columnId: colId },
        }
      : {
          id: `val-${Date.now()}`,
          label: `Valori (${vals.length})`,
          sublabel: inputMode === 'csv' ? 'CSV' : undefined,
          request: { values: vals },
        };

    void runRequest(
      targetMode,
      colId ? { columnId: colId } : { values: vals, columnId: null },
      { resetChain: rootStep }
    );
  };

  const handleUseHitAsQuery = (hit: JoinHit) => {
    const colMeta: ColumnMeta = {
      columnId: hit.columnId,
      displayId: hit.displayId,
      tableId: hit.tableId,
      columnIndex: hit.columnIndex,
      header: hit.header,
      context: hit.context,
      size: hit.columnSize,
      columnType: hit.columnType ?? 'TEXT',
    };
    setInputMode('column');
    setSelectedColumn(colMeta);
    void runRequest(
      viewMode,
      { columnId: hit.columnId },
      {
        pushChain: {
          id: `use-${hit.columnId}-${Date.now()}`,
          label: hit.displayId,
          sublabel: hit.header || undefined,
          columnMeta: colMeta,
          request: { columnId: hit.columnId },
        },
      }
    );
  };

  const handleUseColumnFromDrawer = (col: ColumnMeta) => {
    setInputMode('column');
    setSelectedColumn(col);
    void runRequest(
      viewMode,
      { columnId: col.columnId },
      {
        pushChain: {
          id: `drawer-${col.columnId}-${Date.now()}`,
          label: col.displayId,
          sublabel: col.header || undefined,
          columnMeta: col,
          request: { columnId: col.columnId },
        },
      }
    );
  };

  const handleJumpChain = (index: number) => {
    const target = chain[index];
    if (!target) return;
    setChain((prev) => prev.slice(0, index + 1));
    if (target.request.columnId) {
      setInputMode('column');
      if (target.columnMeta) {
        setSelectedColumn(target.columnMeta);
      }
      void runRequest(viewMode, { columnId: target.request.columnId });
    } else if (target.request.values) {
      setInputMode('values');
      setValues(target.request.values);
      void runRequest(viewMode, { values: target.request.values, columnId: null });
    }
  };

  const activeQuery = searchResult?.query ?? compareResult?.query ?? null;

  return (
    <div className="min-h-screen bg-white pb-16">
      <HeaderBar
        info={info}
        connected={connected}
        loadingInfo={loadingInfo}
        viewMode={viewMode}
        onViewModeChange={handleViewModeChange}
        onRefreshInfo={() => void loadInfo()}
      />

      <main className="mx-auto max-w-6xl space-y-4 px-4 pt-5 sm:px-6">
        {!connected && !loadingInfo && (
          <div className="rounded-md border border-red-200 bg-red-50/70 p-4 text-xs text-red-900">
            <p className="font-semibold">Backend HTTP non raggiungibile su /api/info.</p>
            <p className="mt-1 text-red-800">
              Avvia il server Java con uno di questi comandi e poi clicca "Aggiorna":
            </p>
            <pre className="mt-2 overflow-x-auto rounded border border-red-200 bg-white px-3 py-2 font-mono text-[11px] text-gray-800">
              {`.\\scripts\\web.ps1 -Index toy-index\n# oppure sull'indice completo:\n.\\scripts\\web.ps1 -Index index`}
            </pre>
          </div>
        )}

        <QueryPanel
          inputMode={inputMode}
          onInputModeChange={setInputMode}
          viewMode={viewMode}
          values={values}
          onValuesChange={setValues}
          selectedColumn={selectedColumn}
          onSelectColumn={setSelectedColumn}
          algorithm={algorithm}
          onAlgorithmChange={setAlgorithm}
          k={k}
          onKChange={setK}
          tieBreaker={tieBreaker}
          onTieBreakerChange={setTieBreaker}
          sameType={sameType}
          onSameTypeChange={setSameType}
          normalizer={normalizer}
          onNormalizerChange={setNormalizer}
          hasStoredTokens={info?.hasStoredTokens ?? true}
          numColumns={info?.numColumns ?? 0}
          loading={loading}
          onRun={handlePanelRun}
        />

        {error && (
          <div className="rounded-md border border-red-200 bg-red-50 px-3.5 py-2.5 text-xs text-red-800">
            {error}
          </div>
        )}

        <ChainBreadcrumb
          chain={chain}
          onJumpTo={handleJumpChain}
          onClear={() => setChain((prev) => prev.slice(-1))}
        />

        {activeQuery && (
          <QueryTelemetry query={activeQuery} totalColumns={info?.numColumns ?? 0} />
        )}

        {viewMode === 'search' && searchResult && (
          <div className="space-y-3">
            {/* Inline stats strip */}
            <div className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-gray-200 bg-gray-50 px-3.5 py-2 font-mono text-xs text-gray-700">
              <div className="flex flex-wrap items-center gap-x-5 gap-y-1">
                <span>
                  <span className="text-gray-400">algo:</span>{' '}
                  <strong className="text-gray-900">{searchResult.algorithm}</strong>
                </span>
                <span className="tabular-nums">
                  <span className="text-gray-400">tempo:</span>{' '}
                  <strong className="text-gray-900">
                    {fmtMs(searchResult.stats.elapsedMillis)}
                  </strong>{' '}
                  <span className="text-gray-400">
                    ({fmtInt(searchResult.stats.elapsedMicros)} µs)
                  </span>
                </span>
                <span className="tabular-nums">
                  <span className="text-gray-400">postings:</span>{' '}
                  <strong className="text-gray-900">
                    {fmtInt(searchResult.stats.postingsRead)}
                  </strong>
                </span>
                <span className="tabular-nums">
                  <span className="text-gray-400">candidati:</span>{' '}
                  <strong className="text-gray-900">
                    {fmtInt(searchResult.stats.candidates)}
                  </strong>
                </span>
                <span className="tabular-nums">
                  <span className="text-gray-400">token trovati:</span>{' '}
                  <strong className="text-gray-900">
                    {fmtInt(searchResult.stats.tokensFound)}/{fmtInt(searchResult.stats.querySize)}
                  </strong>
                </span>
              </div>
              <span className="text-[11px] text-gray-500">
                top-{searchResult.hits.length} risultati
              </span>
            </div>

            <HitList
              hits={searchResult.hits}
              hasStoredTokens={info?.hasStoredTokens ?? true}
              onUseAsQuery={handleUseHitAsQuery}
              onInspectColumn={setInspectedColumnId}
            />
          </div>
        )}

        {viewMode === 'compare' && compareResult && (
          <CompareView
            data={compareResult}
            hasStoredTokens={info?.hasStoredTokens ?? true}
            onUseAsQuery={handleUseHitAsQuery}
            onInspectColumn={setInspectedColumnId}
          />
        )}
      </main>

      <ColumnDrawer
        columnId={inspectedColumnId}
        onClose={() => setInspectedColumnId(null)}
        onUseColumn={handleUseColumnFromDrawer}
      />
    </div>
  );
}
