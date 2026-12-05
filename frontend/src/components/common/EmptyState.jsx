import { Inbox } from 'lucide-react';

export default function EmptyState({
  icon: Icon = Inbox,
  title = 'No data available',
  message = 'No records have been captured for this view yet.',
  action,
}) {
  return (
    <div className="state-box">
      <span className="state-icon">
        <Icon size={20} />
      </span>
      <h3 className="state-title">{title}</h3>
      <p className="state-message">{message}</p>
      {action && <div style={{ marginTop: 4 }}>{action}</div>}
    </div>
  );
}
