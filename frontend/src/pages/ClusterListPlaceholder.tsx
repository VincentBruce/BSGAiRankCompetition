export function ClusterListPlaceholder() {
  return (
    <section className="page-panel" aria-labelledby="clusters-page-title">
      <div className="page-head">
        <div>
          <p className="eyebrow">Clusters</p>
          <h1 id="clusters-page-title">ClickHouse 集群</h1>
        </div>
        <span className="phase-badge">集群列表占位</span>
      </div>
      <p className="page-lead">
        系统后台汇总生命周期、健康、监控和 Day2 运维状态。真实列表数据接入由后续
        Phase 03.02 承接，本阶段不展示假业务数据。
      </p>
      <div className="placeholder-grid" aria-label="后续接入边界">
        <article>
          <span>范围</span>
          <strong>列表入口</strong>
          <p>后续展示集群名称、所属环境、副本数、就绪状态、监控状态和最近操作。</p>
        </article>
        <article>
          <span>边界</span>
          <strong>仅调用后端 API</strong>
          <p>浏览器不直接访问 Kubernetes、Prometheus、ClickHouse 或 Secret。</p>
        </article>
      </div>
    </section>
  );
}
