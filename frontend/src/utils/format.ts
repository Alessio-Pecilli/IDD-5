import type { ColumnTypeKey } from '../types';

export function fmtInt(n: number): string {
  return Math.round(n).toLocaleString('it-IT');
}

export function fmtMs(ms: number): string {
  if (ms < 100) {
    return `${ms.toLocaleString('it-IT', { minimumFractionDigits: 2, maximumFractionDigits: 2 })} ms`;
  }
  return `${ms.toLocaleString('it-IT', { minimumFractionDigits: 1, maximumFractionDigits: 1 })} ms`;
}

export function fmtPct(ratio: number, digits = 0): string {
  return `${(ratio * 100).toLocaleString('it-IT', {
    minimumFractionDigits: digits,
    maximumFractionDigits: digits,
  })}%`;
}

export function typeLabelClass(type?: ColumnTypeKey): string {
  switch (type) {
    case 'NUMERIC':
      return 'text-blue-700 bg-blue-50 border-blue-200';
    case 'DATE':
      return 'text-purple-700 bg-purple-50 border-purple-200';
    case 'EMPTY':
      return 'text-gray-500 bg-gray-100 border-gray-200';
    case 'TEXT':
    default:
      return 'text-gray-700 bg-gray-100 border-gray-200';
  }
}

export function docFreqClass(df: number, maxColumns: number): string {
  if (df === 0) {
    return 'text-gray-400 border-gray-200 bg-gray-50 line-through';
  }
  const heavyThreshold = Math.max(500, Math.round(maxColumns * 0.01));
  if (df >= heavyThreshold) {
    return 'text-red-800 border-red-200 bg-red-50';
  }
  return 'text-gray-800 border-gray-200 bg-white';
}
