import { Loader2 } from 'lucide-react';

export default function LoadingState({ message = 'Loading telemetry data...' }) {
  return (
    <div className="state-box" role="status" aria-live="polite">
      <span className="state-icon">
        <Loader2 size={20} className="spinner" />
      </span>
      <p className="state-message">{message}</p>
    </div>
  );
}
