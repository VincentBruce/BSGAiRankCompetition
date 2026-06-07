import type { CredentialAuditItemResponse } from '../../api/credentialTypes';
import { StatusBadge } from './ClusterListPage';
import {
  getAuditActionText,
  getAuditResultDisplay,
  sanitizeCredentialPlainText,
} from './credentialDisplay';

export function CredentialAuditList({
  items,
}: {
  items: CredentialAuditItemResponse[];
}) {
  if (items.length === 0) {
    return <p className="state-text">暂无审计记录</p>;
  }

  return (
    <div className="table-scroll">
      <table aria-label="凭据审计列表">
        <thead>
          <tr>
            <th>createdAt</th>
            <th>action</th>
            <th>result</th>
            <th>actor</th>
            <th>message</th>
          </tr>
        </thead>
        <tbody>
          {items.map((item) => (
            <tr key={item.id}>
              <td className="mono">{item.createdAt}</td>
              <td>{getAuditActionText(item.action)}</td>
              <td>
                <StatusBadge value={getAuditResultDisplay(item.result)} />
              </td>
              <td className="mono">{item.actor}</td>
              <td>{sanitizeCredentialPlainText(item.message)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
