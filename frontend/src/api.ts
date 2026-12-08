import type {
  ColumnDetail,
  ColumnMeta,
  CompareResponse,
  IndexInfo,
  SearchRequestBody,
  SearchResponse,
} from './types';

async function requestJson<T>(url: string, init?: RequestInit): Promise<T> {
  const res = await fetch(url, init);
  const text = await res.text();
  let data: unknown = null;
  if (text) {
    try {
      data = JSON.parse(text);
    } catch {
      throw new Error(`Risposta non valida dal server (HTTP ${res.status})`);
    }
  }
  if (!res.ok) {
    const errMsg =
      data && typeof data === 'object' && 'error' in data && typeof (data as { error: unknown }).error === 'string'
        ? (data as { error: string }).error
        : `Errore HTTP ${res.status}`;
    throw new Error(errMsg);
  }
  return data as T;
}

export function fetchInfo(): Promise<IndexInfo> {
  return requestJson<IndexInfo>('/api/info');
}

export function executeSearch(body: SearchRequestBody): Promise<SearchResponse> {
  return requestJson<SearchResponse>('/api/search', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  });
}

export function executeCompare(body: SearchRequestBody): Promise<CompareResponse> {
  return requestJson<CompareResponse>('/api/compare', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  });
}

export async function fetchSample(params: {
  minSize: number;
  maxSize: number;
  seed: number;
  count?: number;
}): Promise<ColumnMeta[]> {
  const qs = new URLSearchParams({
    minSize: String(params.minSize),
    maxSize: String(params.maxSize),
    seed: String(params.seed),
    count: String(params.count ?? 1),
  });
  const data = await requestJson<{ samples: ColumnMeta[] }>(`/api/sample?${qs}`);
  return data.samples;
}

export async function browseColumns(query: string, limit = 24): Promise<ColumnMeta[]> {
  const qs = new URLSearchParams({
    q: query,
    limit: String(limit),
  });
  const data = await requestJson<{ columns: ColumnMeta[] }>(`/api/columns?${qs}`);
  return data.columns;
}

export function inspectColumn(columnId: string): Promise<ColumnDetail> {
  const qs = new URLSearchParams({ id: columnId });
  return requestJson<ColumnDetail>(`/api/column?${qs}`);
}
