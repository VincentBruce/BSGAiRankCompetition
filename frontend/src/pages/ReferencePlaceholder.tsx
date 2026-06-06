export function ReferencePlaceholder() {
  return (
    <section className="page-panel" aria-labelledby="reference-page-title">
      <div className="page-head">
        <div>
          <p className="eyebrow">Reference</p>
          <h1 id="reference-page-title">信息来源</h1>
        </div>
        <span className="phase-badge">信息来源占位</span>
      </div>
      <p className="page-lead">
        控制台只展示系统后台聚合后的状态、指标和证据摘要，前端不会直接访问底层系统。
      </p>
      <div className="source-grid" aria-label="信息来源矩阵">
        <article>
          <span>平台记录</span>
          <p>集群规格、操作任务、任务历史、诊断报告索引。</p>
        </article>
        <article>
          <span>集群状态</span>
          <p>UnitSet、Unit / Pod、事件与 Ready 状态。</p>
        </article>
        <article>
          <span>监控指标</span>
          <p>Prometheus 优先；ClickHouse 业务指标可按指标粒度系统表兜底。</p>
        </article>
        <article>
          <span>凭据来源</span>
          <p>Kubernetes Secret 是密码唯一来源；页面默认掩码展示。</p>
        </article>
      </div>
    </section>
  );
}
