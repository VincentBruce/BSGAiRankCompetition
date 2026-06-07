export type CreateResidualBlocker = {
  kind: string;
  namespace: string;
  name: string;
};

export function CreateResidualBlockerList({
  blockers,
}: {
  blockers: CreateResidualBlocker[];
}) {
  if (blockers.length === 0) {
    return null;
  }

  return (
    <section className="blocker-list" aria-label="残留资源列表">
      <h2>残留资源阻断创建</h2>
      <div className="table-scroll">
        <table aria-label="残留 Kubernetes 资源">
          <thead>
            <tr>
              <th>Kind</th>
              <th>Namespace</th>
              <th>Name</th>
            </tr>
          </thead>
          <tbody>
            {blockers.map((blocker) => (
              <tr key={`${blocker.kind}:${blocker.namespace}:${blocker.name}`}>
                <td className="mono">{blocker.kind}</td>
                <td className="mono">{blocker.namespace}</td>
                <td className="mono">{blocker.name}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </section>
  );
}
