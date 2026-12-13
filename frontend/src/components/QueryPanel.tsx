import { useEffect, useMemo, useRef, useState } from 'react';
import Papa from 'papaparse';
import { browseColumns, fetchSample, inspectColumn } from '../api';
import { QUERY_PRESETS, SAMPLE_CSV_CONTENT, SAMPLE_CSV_NAME } from '../presets';
import type {
  AlgorithmKey,
  ColumnMeta,
  InputMode,
  NormalizerKey,
  TieBreakerKey,
  ViewMode,
} from '../types';
import { fmtInt, typeLabelClass } from '../utils/format';

interface ParsedCsv {
  fileName: string;
  headers: string[];
  rows: string[][];
}

interface QueryPanelProps {
  inputMode: InputMode;
  onInputModeChange: (mode: InputMode) => void;
  viewMode: ViewMode;
  values: string[];
  onValuesChange: (vals: string[]) => void;
  selectedColumn: ColumnMeta | null;
  onSelectColumn: (col: ColumnMeta | null) => void;
  algorithm: AlgorithmKey;
  onAlgorithmChange: (algo: AlgorithmKey) => void;
  k: number;
  onKChange: (k: number) => void;
  tieBreaker: TieBreakerKey;
  onTieBreakerChange: (tb: TieBreakerKey) => void;
  sameType: boolean;
  onSameTypeChange: (v: boolean) => void;
  normalizer: NormalizerKey;
  onNormalizerChange: (n: NormalizerKey) => void;
  hasStoredTokens: boolean;
  numColumns: number;
  loading: boolean;
  onRun: (override?: { values?: string[]; columnId?: string | null; mode?: ViewMode }) => void;
}

function splitTokens(raw: string): string[] {
  return raw
    .split(/[\n|;]+/)
    .map((s) => s.trim())
    .filter(Boolean);
}

export function QueryPanel({
  inputMode,
  onInputModeChange,
  viewMode,
  values,
  onValuesChange,
  selectedColumn,
  onSelectColumn,
  algorithm,
  onAlgorithmChange,
  k,
  onKChange,
  tieBreaker,
  onTieBreakerChange,
  sameType,
  onSameTypeChange,
  normalizer,
  onNormalizerChange,
  hasStoredTokens,
  numColumns,
  loading,
  onRun,
}: QueryPanelProps) {
  const [draft, setDraft] = useState('');
  const [csv, setCsv] = useState<ParsedCsv | null>(null);
  const [csvColIndex, setCsvColIndex] = useState<number>(0);
  const [csvDragOver, setCsvDragOver] = useState(false);
  const [csvError, setCsvError] = useState<string | null>(null);
  const fileInputRef = useRef<HTMLInputElement | null>(null);

  const [colFilter, setColFilter] = useState('');
  const [colResults, setColResults] = useState<ColumnMeta[]>([]);
  const [loadingCols, setLoadingCols] = useState(false);
  const [siblingCols, setSiblingCols] = useState<ColumnMeta[]>([]);
  const [loadingSiblings, setLoadingSiblings] = useState(false);

  const [minSize, setMinSize] = useState<number>(numColumns > 1000 ? 5 : 3);
  const [maxSize, setMaxSize] = useState<number>(50);
  const [seed, setSeed] = useState<number>(1);
  const [sampling, setSampling] = useState(false);
  const [sampleError, setSampleError] = useState<string | null>(null);

  useEffect(() => {
    setMinSize(numColumns > 1000 ? 5 : 3);
  }, [numColumns]);

  useEffect(() => {
    setColFilter('');
  }, [selectedColumn?.columnId]);

  useEffect(() => {
    if (inputMode !== 'column' || !selectedColumn || colFilter.trim() !== '') return;
    let cancelled = false;
    setLoadingSiblings(true);
    inspectColumn(selectedColumn.columnId)
      .then((detail) => {
        if (!cancelled) {
          setSiblingCols(
            detail.siblingColumns.length > 0 ? detail.siblingColumns : [selectedColumn]
          );
        }
      })
      .catch(() => {
        if (!cancelled) setSiblingCols([selectedColumn]);
      })
      .finally(() => {
        if (!cancelled) setLoadingSiblings(false);
      });
    return () => {
      cancelled = true;
    };
  }, [inputMode, selectedColumn, colFilter]);

  useEffect(() => {
    if (inputMode !== 'column') return;
    if (selectedColumn && colFilter.trim() === '') return;
    let cancelled = false;
    const timer = window.setTimeout(async () => {
      setLoadingCols(true);
      try {
        const list = await browseColumns(colFilter, 30);
        if (!cancelled) setColResults(list);
      } catch {
        if (!cancelled) setColResults([]);
      } finally {
        if (!cancelled) setLoadingCols(false);
      }
    }, 180);
    return () => {
      cancelled = true;
      window.clearTimeout(timer);
    };
  }, [inputMode, colFilter, selectedColumn]);

  const addFromDraft = () => {
    const added = splitTokens(draft);
    if (added.length === 0) return;
    onValuesChange([...values, ...added]);
    setDraft('');
  };

  const handleDraftKeyDown = (e: React.KeyboardEvent<HTMLInputElement>) => {
    if (e.key === 'Enter' && (e.ctrlKey || e.metaKey)) {
      e.preventDefault();
      const extra = splitTokens(draft);
      const next = extra.length > 0 ? [...values, ...extra] : values;
      if (extra.length > 0) {
        onValuesChange(next);
        setDraft('');
      }
      onRun({ values: next, columnId: null });
      return;
    }
    if (e.key === 'Enter' || e.key === '|') {
      e.preventDefault();
      addFromDraft();
    } else if (e.key === 'Backspace' && draft === '' && values.length > 0) {
      onValuesChange(values.slice(0, -1));
    }
  };

  const parseCsvText = (fileName: string, text: string) => {
    setCsvError(null);
    const parsed = Papa.parse<string[]>(text, {
      skipEmptyLines: true,
      delimiter: fileName.toLowerCase().endsWith('.tsv') ? '\t' : '',
    });
    const rawRows = parsed.data.filter((r) => r.some((cell) => cell.trim() !== ''));
    if (rawRows.length < 2) {
      setCsvError('Il file deve avere almeno una riga di intestazione e una riga dati.');
      return;
    }
    const headers = rawRows[0].map((h, i) => (h.trim() ? h.trim() : `col_${i}`));
    const rows = rawRows.slice(1);
    const bestCol = headers.length > 1 ? 1 : 0;
    setCsv({ fileName, headers, rows });
    setCsvColIndex(bestCol);
    const extracted = rows.map((r) => r[bestCol] ?? '').filter((v) => v.trim() !== '');
    onValuesChange(extracted);
  };

  const handleCsvFile = (file: File) => {
    const reader = new FileReader();
    reader.onload = () => {
      if (typeof reader.result === 'string') {
        parseCsvText(file.name, reader.result);
      }
    };
    reader.readAsText(file, 'utf-8');
  };

  const handleSelectCsvColumn = (idx: number) => {
    if (!csv) return;
    setCsvColIndex(idx);
    const extracted = csv.rows.map((r) => r[idx] ?? '').filter((v) => v.trim() !== '');
    onValuesChange(extracted);
    onRun({ values: extracted, columnId: null });
  };

  const handleExtractSample = async (explicitSeed?: number) => {
    const usedSeed = explicitSeed ?? seed;
    setSampling(true);
    setSampleError(null);
    try {
      const list = await fetchSample({ minSize, maxSize, seed: usedSeed, count: 1 });
      if (list.length === 0) {
        setSampleError(`Nessuna colonna con |Q| tra ${minSize} e ${maxSize}.`);
        return;
      }
      const picked = list[0];
      onSelectColumn(picked);
      setSeed(usedSeed + 1);
      onRun({ columnId: picked.columnId });
    } catch (err) {
      setSampleError(err instanceof Error ? err.message : 'Errore nel campionamento');
    } finally {
      setSampling(false);
    }
  };

  const csvDistinctCount = useMemo(() => {
    if (!csv) return 0;
    return new Set(
      csv.rows.map((r) => (r[csvColIndex] ?? '').trim().toLowerCase()).filter(Boolean)
    ).size;
  }, [csv, csvColIndex]);

  const isLuceneSingle = viewMode === 'search' && algorithm === 'lucene';
  const usesColumnQuery = inputMode === 'column' || inputMode === 'sample';

  const canRun = usesColumnQuery
    ? Boolean(selectedColumn)
    : values.length > 0 || splitTokens(draft).length > 0;

  const triggerRun = (modeOverride?: ViewMode) => {
    if (usesColumnQuery) {
      if (selectedColumn) {
        onRun({ columnId: selectedColumn.columnId, mode: modeOverride });
      }
      return;
    }
    const extra = splitTokens(draft);
    const next = extra.length > 0 ? [...values, ...extra] : values;
    if (extra.length > 0) {
      onValuesChange(next);
      setDraft('');
    }
    onRun({ values: next, columnId: null, mode: modeOverride });
  };

  const tabs: { key: InputMode; label: string; disabled?: boolean }[] = [
    { key: 'values', label: 'Valori' },
    { key: 'csv', label: 'CSV / TSV' },
    { key: 'column', label: 'Colonna indicizzata', disabled: !hasStoredTokens },
    { key: 'sample', label: 'Sample casuale', disabled: !hasStoredTokens },
  ];

  return (
    <section className="rounded-md border border-gray-200 bg-white">
      {/* Input mode tabs */}
      <div className="flex flex-wrap items-center justify-between border-b border-gray-200 bg-gray-50 px-4">
        <div className="flex flex-wrap gap-1">
          {tabs.map((tab) => {
            const active = inputMode === tab.key;
            return (
              <button
                key={tab.key}
                type="button"
                disabled={tab.disabled}
                onClick={() => onInputModeChange(tab.key)}
                title={tab.disabled ? 'Richiede token memorizzati nell’indice' : undefined}
                className={`border-b-2 px-3 py-2.5 text-xs font-medium transition-colors ${
                  active
                    ? 'border-gray-900 text-gray-900'
                    : tab.disabled
                      ? 'cursor-not-allowed border-transparent text-gray-400'
                      : 'border-transparent text-gray-600 hover:text-gray-900'
                }`}
              >
                {tab.label}
              </button>
            );
          })}
        </div>
        <span className="hidden text-[11px] text-gray-400 sm:inline">Ctrl+Invio per cercare</span>
      </div>

      {/* Input body */}
      <div className="p-4">
        {inputMode === 'values' && (
          <div className="space-y-2.5">
            <div className="flex items-center justify-between text-xs">
              <label className="font-medium text-gray-700">
                Valori della colonna query Q{' '}
                <span className="font-normal text-gray-400">
                  (Invio o <code className="font-mono">|</code> per aggiungere)
                </span>
              </label>
              {values.length > 0 && (
                <button
                  type="button"
                  onClick={() => onValuesChange([])}
                  className="text-gray-500 hover:text-red-700 hover:underline"
                >
                  Svuota ({values.length})
                </button>
              )}
            </div>

            <div className="flex min-h-[44px] flex-wrap items-center gap-1.5 rounded border border-gray-300 bg-white px-2.5 py-1.5 focus-within:border-gray-900">
              {values.map((val, idx) => (
                <span
                  key={`${val}-${idx}`}
                  className="inline-flex items-center gap-1 rounded border border-gray-200 bg-gray-100 px-2 py-0.5 font-mono text-xs text-gray-800"
                >
                  <span className="max-w-[200px] truncate">{val}</span>
                  <button
                    type="button"
                    onClick={() => onValuesChange(values.filter((_, i) => i !== idx))}
                    className="ml-0.5 text-gray-400 hover:text-gray-900"
                    aria-label={`Rimuovi ${val}`}
                  >
                    ×
                  </button>
                </span>
              ))}
              <input
                type="text"
                value={draft}
                onChange={(e) => setDraft(e.target.value)}
                onKeyDown={handleDraftKeyDown}
                onPaste={(e) => {
                  const pasted = e.clipboardData.getData('text');
                  if (/[\n|;]/.test(pasted)) {
                    e.preventDefault();
                    const items = splitTokens(pasted);
                    if (items.length > 0) onValuesChange([...values, ...items]);
                  }
                }}
                placeholder={
                  values.length === 0 ? 'Roma | Milano | Napoli | Torino ...' : 'Aggiungi...'
                }
                className="min-w-[180px] flex-1 bg-transparent py-0.5 text-sm text-gray-900 placeholder:text-gray-400 focus:outline-none"
              />
              {draft.trim() && (
                <button
                  type="button"
                  onClick={addFromDraft}
                  className="rounded border border-gray-300 bg-gray-50 px-2 py-0.5 text-xs text-gray-700 hover:bg-gray-100"
                >
                  Aggiungi
                </button>
              )}
            </div>

            <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-xs text-gray-500">
              <span>Esempi:</span>
              {QUERY_PRESETS.map((preset) => (
                <button
                  key={preset.id}
                  type="button"
                  title={preset.description}
                  onClick={() => {
                    onValuesChange(preset.values);
                    setDraft('');
                    onRun({ values: preset.values, columnId: null });
                  }}
                  className="text-blue-700 hover:underline"
                >
                  {preset.label}
                </button>
              ))}
            </div>
          </div>
        )}

        {inputMode === 'csv' && (
          <div className="space-y-3">
            <div className="flex flex-wrap items-center gap-3">
              <div
                onDragOver={(e) => {
                  e.preventDefault();
                  setCsvDragOver(true);
                }}
                onDragLeave={() => setCsvDragOver(false)}
                onDrop={(e) => {
                  e.preventDefault();
                  setCsvDragOver(false);
                  const file = e.dataTransfer.files?.[0];
                  if (file) handleCsvFile(file);
                }}
                onClick={() => fileInputRef.current?.click()}
                className={`flex-1 cursor-pointer rounded border border-dashed px-4 py-3 text-xs transition-colors ${
                  csvDragOver
                    ? 'border-blue-600 bg-blue-50/50'
                    : 'border-gray-300 bg-gray-50 hover:border-gray-400'
                }`}
              >
                <input
                  ref={fileInputRef}
                  type="file"
                  accept=".csv,.tsv,.txt"
                  className="hidden"
                  onChange={(e) => {
                    const file = e.target.files?.[0];
                    if (file) handleCsvFile(file);
                  }}
                />
                <span className="font-medium text-gray-800">
                  {csv
                    ? `${csv.fileName} (${fmtInt(csv.rows.length)} righe, ${csv.headers.length} colonne)`
                    : 'Seleziona o trascina un file .csv / .tsv'}
                </span>
                <span className="ml-2 text-gray-500">
                  — clicca l'intestazione di una colonna per usarla come query
                </span>
              </div>

              <button
                type="button"
                onClick={() => parseCsvText(SAMPLE_CSV_NAME, SAMPLE_CSV_CONTENT)}
                className="rounded border border-gray-300 bg-white px-3 py-2 text-xs font-medium text-gray-700 hover:bg-gray-50"
              >
                Carica CSV di esempio
              </button>
            </div>

            {csvError && <p className="text-xs text-red-700">{csvError}</p>}

            {csv && (
              <div className="overflow-hidden rounded border border-gray-200">
                <div className="flex flex-wrap items-center justify-between bg-gray-50 px-3 py-1.5 text-[11px] text-gray-600">
                  <span>
                    Colonna attiva:{' '}
                    <strong className="font-mono text-gray-900">
                      #{csvColIndex} ({csv.headers[csvColIndex]})
                    </strong>
                  </span>
                  <span className="tabular-nums">
                    {fmtInt(csvDistinctCount)} valori distinti · prime {Math.min(6, csv.rows.length)} righe
                  </span>
                </div>
                <div className="overflow-x-auto">
                  <table className="w-full border-collapse text-left text-xs">
                    <thead>
                      <tr className="border-y border-gray-200 bg-white">
                        {csv.headers.map((header, idx) => {
                          const selected = idx === csvColIndex;
                          return (
                            <th key={`${header}-${idx}`} className="p-0">
                              <button
                                type="button"
                                onClick={() => handleSelectCsvColumn(idx)}
                                className={`w-full border-b-2 px-3 py-2 text-left font-medium ${
                                  selected
                                    ? 'border-blue-700 bg-blue-50 text-blue-900'
                                    : 'border-transparent text-gray-700 hover:bg-gray-50'
                                }`}
                              >
                                {header}
                                <span className="ml-1.5 font-mono text-[10px] text-gray-400">
                                  #{idx}
                                </span>
                              </button>
                            </th>
                          );
                        })}
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-gray-100 font-mono text-[11px]">
                      {csv.rows.slice(0, 6).map((row, rIdx) => (
                        <tr key={rIdx}>
                          {csv.headers.map((_, cIdx) => (
                            <td
                              key={cIdx}
                              onClick={() => handleSelectCsvColumn(cIdx)}
                              className={`cursor-pointer truncate px-3 py-1.5 ${
                                cIdx === csvColIndex
                                  ? 'bg-blue-50/40 text-gray-900'
                                  : 'text-gray-600 hover:bg-gray-50'
                              }`}
                            >
                              {row[cIdx] ?? ''}
                            </td>
                          ))}
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </div>
            )}
          </div>
        )}

        {inputMode === 'column' && (() => {
          const showingSiblings = Boolean(selectedColumn) && colFilter.trim() === '';
          const displayedCols = showingSiblings ? siblingCols : colResults;
          const isLoadingList = showingSiblings ? loadingSiblings : loadingCols;
          return (
          <div className="space-y-2.5">
            {selectedColumn && (
              <div className="flex flex-wrap items-center justify-between gap-2 rounded border border-blue-200 bg-blue-50/60 px-3 py-2 text-xs text-gray-800">
                <div className="min-w-0">
                  <span className="text-gray-500">Colonna query attiva: </span>
                  <strong className="font-mono text-gray-900">{selectedColumn.displayId}</strong>
                  {selectedColumn.header ? ` [${selectedColumn.header}]` : ''} ·{' '}
                  <span className="font-mono">{selectedColumn.columnType}</span> · |Q| ={' '}
                  <span className="tabular-nums font-mono">{fmtInt(selectedColumn.size)}</span>
                </div>
                <button
                  type="button"
                  onClick={() => {
                    onSelectColumn(null);
                    setColFilter('');
                  }}
                  className="shrink-0 text-blue-700 hover:underline"
                >
                  Sfoglia indice
                </button>
              </div>
            )}

            <input
              type="text"
              value={colFilter}
              onChange={(e) => setColFilter(e.target.value)}
              placeholder="Filtra per id colonna (es. italian_cities#0), header o contesto..."
              className="w-full rounded border border-gray-300 px-3 py-1.5 text-sm text-gray-900 placeholder:text-gray-400 focus:border-gray-900 focus:outline-none"
            />

            <div className="max-h-52 overflow-y-auto rounded border border-gray-200">
              {showingSiblings && (
                <div className="border-b border-gray-200 bg-gray-50 px-3 py-1 text-[11px] font-medium text-gray-600">
                  Colonne della tabella selezionata ({displayedCols.length}) — clicca una colonna per usarla come query
                </div>
              )}
              {isLoadingList ? (
                <div className="px-3 py-4 text-center text-xs text-gray-500">Caricamento...</div>
              ) : displayedCols.length === 0 ? (
                <div className="px-3 py-4 text-center text-xs text-gray-500">
                  Nessuna colonna trovata.
                </div>
              ) : (
                <table className="w-full border-collapse text-left text-xs">
                  <thead className="sticky top-0 bg-gray-50 text-[11px] text-gray-500">
                    <tr className="border-b border-gray-200">
                      <th className="px-3 py-1.5 font-medium">Colonna</th>
                      <th className="px-3 py-1.5 font-medium">Header</th>
                      <th className="px-3 py-1.5 font-medium">Tipo</th>
                      <th className="px-3 py-1.5 text-right font-medium">|X|</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-gray-100">
                    {displayedCols.map((col) => {
                      const isSelected = selectedColumn?.columnId === col.columnId;
                      return (
                        <tr
                          key={col.columnId}
                          onClick={() => {
                            setColFilter('');
                            onSelectColumn(col);
                            onRun({ columnId: col.columnId });
                          }}
                          className={`cursor-pointer ${
                            isSelected ? 'bg-blue-50' : 'hover:bg-gray-50'
                          }`}
                        >
                          <td className="max-w-[260px] truncate px-3 py-1.5 font-mono text-gray-900">
                            {col.displayId}
                          </td>
                          <td className="max-w-[160px] truncate px-3 py-1.5 text-gray-700">
                            {col.header || '—'}
                          </td>
                          <td className="px-3 py-1.5">
                            <span
                              className={`inline-block rounded border px-1.5 py-0.5 font-mono text-[10px] ${typeLabelClass(
                                col.columnType
                              )}`}
                            >
                              {col.columnType}
                            </span>
                          </td>
                          <td className="tabular-nums px-3 py-1.5 text-right font-mono text-gray-600">
                            {fmtInt(col.size)}
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              )}
            </div>
          </div>
          );
        })()}

        {inputMode === 'sample' && (
          <div className="space-y-3">
            <div className="flex flex-wrap items-end gap-3 text-xs">
              <div>
                <label className="mb-1 block text-gray-600">min |Q|</label>
                <input
                  type="number"
                  min={1}
                  max={500}
                  value={minSize}
                  onChange={(e) => setMinSize(Math.max(1, Number(e.target.value) || 1))}
                  className="w-20 rounded border border-gray-300 px-2 py-1.5 font-mono text-xs focus:border-gray-900 focus:outline-none"
                />
              </div>
              <div>
                <label className="mb-1 block text-gray-600">max |Q|</label>
                <input
                  type="number"
                  min={1}
                  max={10000}
                  value={maxSize}
                  onChange={(e) => setMaxSize(Math.max(1, Number(e.target.value) || 50))}
                  className="w-20 rounded border border-gray-300 px-2 py-1.5 font-mono text-xs focus:border-gray-900 focus:outline-none"
                />
              </div>
              <div>
                <label className="mb-1 block text-gray-600">seed</label>
                <input
                  type="number"
                  value={seed}
                  onChange={(e) => setSeed(Number(e.target.value) || 1)}
                  className="w-24 rounded border border-gray-300 px-2 py-1.5 font-mono text-xs focus:border-gray-900 focus:outline-none"
                />
              </div>
              <button
                type="button"
                disabled={sampling}
                onClick={() => handleExtractSample()}
                className="rounded border border-gray-900 bg-gray-900 px-3.5 py-1.5 text-xs font-medium text-white hover:bg-gray-800 disabled:opacity-50"
              >
                {sampling ? 'Estrazione...' : 'Estrai colonna casuale'}
              </button>
            </div>

            {sampleError && <p className="text-xs text-red-700">{sampleError}</p>}

            {selectedColumn && (
              <div className="rounded border border-gray-200 bg-gray-50 px-3 py-2 text-xs text-gray-700">
                Colonna estratta:{' '}
                <strong className="font-mono text-gray-900">{selectedColumn.displayId}</strong>
                {selectedColumn.header ? ` [${selectedColumn.header}]` : ''} ·{' '}
                <span className="font-mono">{selectedColumn.columnType}</span> · |Q| ={' '}
                <span className="tabular-nums font-mono">{fmtInt(selectedColumn.size)}</span>
              </div>
            )}
          </div>
        )}
      </div>

      {/* Controls toolbar */}
      <div className="flex flex-wrap items-center justify-between gap-3 border-t border-gray-200 bg-gray-50 px-4 py-2.5 text-xs">
        <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
          {viewMode === 'search' && (
            <label className="inline-flex items-center gap-1.5 text-gray-600">
              <span>Algoritmo</span>
              <select
                value={algorithm}
                onChange={(e) => {
                  const next = e.target.value as AlgorithmKey;
                  onAlgorithmChange(next);
                  if (next === 'lucene') {
                    onTieBreakerChange('docid');
                    onSameTypeChange(false);
                  }
                }}
                className="rounded border border-gray-300 bg-white px-2 py-1 text-xs text-gray-900 focus:border-gray-900 focus:outline-none"
              >
                <option value="mergeopt">MergeOpt</option>
                <option value="mergelist">MergeList</option>
                <option value="lucene">Lucene BooleanQuery</option>
              </select>
            </label>
          )}

          <label className="inline-flex items-center gap-1.5 text-gray-600">
            <span>k</span>
            <input
              type="number"
              min={1}
              max={200}
              value={k}
              onChange={(e) => onKChange(Math.max(1, Math.min(200, Number(e.target.value) || 1)))}
              className="tabular-nums w-16 rounded border border-gray-300 bg-white px-2 py-1 font-mono text-xs text-gray-900 focus:border-gray-900 focus:outline-none"
            />
          </label>

          <label className="inline-flex items-center gap-1.5 text-gray-600">
            <span>Tie-break</span>
            <select
              value={tieBreaker}
              disabled={isLuceneSingle}
              onChange={(e) => onTieBreakerChange(e.target.value as TieBreakerKey)}
              className="rounded border border-gray-300 bg-white px-2 py-1 text-xs text-gray-900 focus:border-gray-900 focus:outline-none disabled:bg-gray-100 disabled:text-gray-400"
            >
              <option value="docid">docid</option>
              <option value="size">size (Jaccard)</option>
            </select>
          </label>

          <label
            className={`inline-flex items-center gap-1.5 ${
              isLuceneSingle ? 'text-gray-400' : 'cursor-pointer text-gray-700'
            }`}
          >
            <input
              type="checkbox"
              disabled={isLuceneSingle}
              checked={sameType}
              onChange={(e) => onSameTypeChange(e.target.checked)}
              className="rounded border-gray-300"
            />
            <span className="font-mono">--same-type</span>
          </label>

          {!usesColumnQuery && (
            <label className="inline-flex items-center gap-1.5 text-gray-600">
              <span>Normalizer</span>
              <select
                value={normalizer}
                onChange={(e) => onNormalizerChange(e.target.value as NormalizerKey)}
                className="rounded border border-gray-300 bg-white px-2 py-1 text-xs text-gray-900 focus:border-gray-900 focus:outline-none"
              >
                <option value="standard">standard</option>
                <option value="enhanced">enhanced</option>
                <option value="lowercase">lowercase</option>
                <option value="exact">exact</option>
              </select>
            </label>
          )}
        </div>

        <div className="flex items-center gap-2">
          {viewMode === 'search' && (
            <button
              type="button"
              disabled={loading || !canRun}
              onClick={() => triggerRun('compare')}
              className="rounded border border-gray-300 bg-white px-3 py-1.5 text-xs font-medium text-gray-800 hover:bg-gray-100 disabled:opacity-50"
            >
              Confronta 3
            </button>
          )}
          <button
            type="button"
            disabled={loading || !canRun}
            onClick={() => triggerRun()}
            className="rounded bg-gray-900 px-4 py-1.5 text-xs font-medium text-white hover:bg-gray-800 disabled:opacity-50"
          >
            {loading
              ? 'Esecuzione...'
              : viewMode === 'compare'
                ? 'Esegui confronto'
                : 'Cerca'}
          </button>
        </div>
      </div>
    </section>
  );
}
