export type AlgorithmKey = 'mergeopt' | 'mergelist' | 'lucene';
export type TieBreakerKey = 'docid' | 'size';
export type NormalizerKey = 'standard' | 'enhanced' | 'lowercase' | 'exact';
export type ColumnTypeKey = 'TEXT' | 'NUMERIC' | 'DATE' | 'EMPTY';
export type InputMode = 'values' | 'csv' | 'column' | 'sample';
export type ViewMode = 'search' | 'compare';

export interface IndexInfo {
  indexName: string;
  numColumns: number;
  segments: number;
  defaultNormalizer: NormalizerKey;
  hasStoredTokens: boolean;
  algorithms: AlgorithmKey[];
  tieBreakers: TieBreakerKey[];
  normalizers: NormalizerKey[];
}

export interface TokenStat {
  token: string;
  docFreq: number;
}

export interface QueryPayload {
  columnId: string | null;
  displayId: string | null;
  tableId: string | null;
  header: string | null;
  context: string | null;
  rawCount: number;
  tokenCount: number;
  columnType: ColumnTypeKey;
  tokens: string[];
  tokenStats: TokenStat[];
}

export interface SearchStats {
  querySize: number;
  tokensFound: number;
  postingsRead: number;
  candidates: number;
  elapsedMillis: number;
  elapsedMicros: number;
}

export interface JoinHit {
  rank: number;
  columnId: string;
  displayId: string;
  tableId: string;
  columnIndex: number;
  header: string;
  context: string;
  columnType?: ColumnTypeKey;
  overlap: number;
  columnSize: number;
  querySize: number;
  containment: number;
  jaccard: number;
  matchedTokens?: string[];
  extraTokens?: string[];
  siblingHeaders?: string[];
}

export interface SearchResponse {
  algorithm: string;
  algorithmKey: string;
  tieBreaker: string;
  sameType: boolean;
  k: number;
  query: QueryPayload;
  stats: SearchStats;
  hits: JoinHit[];
}

export interface CompareRun {
  key: AlgorithmKey;
  name: string;
  baselineOnly: boolean;
  stats: SearchStats;
  hits: JoinHit[];
}

export interface CompareSummary {
  exactMatchOptVsList: boolean;
  exactMatchOptVsLucene: boolean;
  luceneBaselineOnly: boolean;
  postingsSaved: number;
  postingsSavedRatio: number;
}

export interface CompareResponse {
  k: number;
  tieBreaker: string;
  sameType: boolean;
  query: QueryPayload;
  summary: CompareSummary;
  runs: CompareRun[];
  hits: JoinHit[];
}

export interface ColumnMeta {
  columnId: string;
  displayId: string;
  tableId: string;
  columnIndex: number;
  header: string;
  context: string;
  size: number;
  columnType: ColumnTypeKey;
  tokens?: string[];
}

export interface ColumnDetail extends ColumnMeta {
  hasStoredTokens: boolean;
  tokens: string[];
  siblingColumns: ColumnMeta[];
}

export interface SearchRequestBody {
  values?: string[];
  columnId?: string | null;
  excludeTableId?: string | null;
  k: number;
  algorithm: AlgorithmKey;
  tieBreaker: TieBreakerKey;
  sameType: boolean;
  normalizer: NormalizerKey;
}

export interface ChainStep {
  id: string;
  label: string;
  sublabel?: string;
  columnMeta?: ColumnMeta;
  request: {
    values?: string[];
    columnId?: string;
  };
}
