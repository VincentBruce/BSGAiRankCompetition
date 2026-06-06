export function TaskCenterPlaceholder() {
  return (
    <section className="page-panel" aria-labelledby="tasks-page-title">
      <div className="page-head">
        <div>
          <p className="eyebrow">Tasks</p>
          <h1 id="tasks-page-title">任务中心</h1>
        </div>
        <span className="phase-badge">任务中心占位</span>
      </div>
      <p className="page-lead">
        所有长耗时动作统一记录为操作任务。真实任务列表、任务详情与轮询由后续
        Phase 03.03 接入。
      </p>
      <div className="placeholder-grid" aria-label="任务中心后续范围">
        <article>
          <span>任务范围</span>
          <strong>创建、删除、诊断、重启、扩容、重置凭据</strong>
          <p>本阶段只保留入口，不加载任务记录。</p>
        </article>
        <article>
          <span>执行规则</span>
          <strong>同一集群单活跃任务</strong>
          <p>任务状态、当前步骤、开始和结束时间由系统后台聚合返回。</p>
        </article>
      </div>
    </section>
  );
}
