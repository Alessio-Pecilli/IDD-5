import type { ChainStep } from '../types';

interface ChainBreadcrumbProps {
  chain: ChainStep[];
  onJumpTo: (index: number) => void;
  onClear: () => void;
}

export function ChainBreadcrumb({ chain, onJumpTo, onClear }: ChainBreadcrumbProps) {
  if (chain.length <= 1) {
    return null;
  }

  return (
    <div className="flex flex-wrap items-center justify-between gap-2 border-b border-gray-200 pb-2 text-xs text-gray-600">
      <div className="flex flex-wrap items-center gap-1.5">
        <span className="font-medium text-gray-500">Catena query:</span>
        {chain.map((step, idx) => {
          const isCurrent = idx === chain.length - 1;
          return (
            <span key={step.id} className="inline-flex items-center gap-1.5">
              {idx > 0 && <span className="text-gray-400">/</span>}
              {isCurrent ? (
                <span className="font-mono font-medium text-gray-900">
                  {step.label}
                  {step.sublabel ? ` [${step.sublabel}]` : ''}
                </span>
              ) : (
                <button
                  type="button"
                  onClick={() => onJumpTo(idx)}
                  className="font-mono text-blue-700 hover:underline"
                >
                  {step.label}
                  {step.sublabel ? ` [${step.sublabel}]` : ''}
                </button>
              )}
            </span>
          );
        })}
      </div>
      <button
        type="button"
        onClick={onClear}
        className="text-xs text-gray-500 hover:text-gray-900 hover:underline"
      >
        Reset
      </button>
    </div>
  );
}
