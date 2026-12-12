import type { IndexInfo, ViewMode } from '../types';
import { fmtInt } from '../utils/format';

interface HeaderBarProps {
  info: IndexInfo | null;
  connected: boolean;
  loadingInfo: boolean;
  viewMode: ViewMode;
  onViewModeChange: (mode: ViewMode) => void;
  onRefreshInfo: () => void;
}

export function HeaderBar({
  info,
  connected,
  loadingInfo,
  viewMode,
  onViewModeChange,
  onRefreshInfo,
}: HeaderBarProps) {
  return (
    <header className="border-b border-gray-200 bg-white">
      <div className="mx-auto flex max-w-6xl flex-wrap items-center justify-between gap-4 px-4 sm:px-6">
        <div className="flex items-center gap-6">
          <div className="py-3">
            <span className="text-sm font-semibold tracking-tight text-gray-900">
              Joinable Table Search
            </span>
            <span className="ml-2 hidden text-xs text-gray-400 sm:inline">
              MergeList / Apache Lucene
            </span>
          </div>

          <nav className="flex items-center gap-1" aria-label="Modalità">
            <button
              type="button"
              onClick={() => onViewModeChange('search')}
              className={`border-b-2 px-3 py-3.5 text-xs font-medium transition-colors ${
                viewMode === 'search'
                  ? 'border-gray-900 text-gray-900'
                  : 'border-transparent text-gray-500 hover:text-gray-800'
              }`}
            >
              Ricerca
            </button>
            <button
              type="button"
              onClick={() => onViewModeChange('compare')}
              className={`border-b-2 px-3 py-3.5 text-xs font-medium transition-colors ${
                viewMode === 'compare'
                  ? 'border-gray-900 text-gray-900'
                  : 'border-transparent text-gray-500 hover:text-gray-800'
              }`}
            >
              Confronto algoritmi
            </button>
          </nav>
        </div>

        <div className="flex items-center gap-3 py-2 text-xs text-gray-600">
          <div className="flex items-center gap-2 font-mono">
            <span
              className={`inline-block h-2 w-2 rounded-full ${
                connected ? 'bg-green-600' : 'bg-red-600'
              }`}
            />
            {connected && info ? (
              <span>
                {info.indexName}{' '}
                <span className="text-gray-400">({fmtInt(info.numColumns)} colonne)</span>
              </span>
            ) : (
              <span className="text-red-700">
                {loadingInfo ? 'connessione...' : 'server non raggiungibile'}
              </span>
            )}
          </div>
          <button
            type="button"
            onClick={onRefreshInfo}
            disabled={loadingInfo}
            className="rounded border border-gray-300 bg-white px-2 py-1 text-xs text-gray-700 hover:bg-gray-50 disabled:opacity-50"
          >
            Aggiorna
          </button>
        </div>
      </div>
    </header>
  );
}
