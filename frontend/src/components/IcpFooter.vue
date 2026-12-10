<template>
  <footer class="icp-footer">
    <a
      href="https://beian.miit.gov.cn/"
      target="_blank"
      rel="noopener noreferrer"
    >
      苏ICP备2026079319号-2
    </a>
    <a
      class="public-security-filing"
      href="https://beian.mps.gov.cn/#/query/webSearch?code=32058302007276"
      target="_blank"
      rel="noopener noreferrer"
    >
      <img
        src="/brand/public-security-filing.png"
        alt=""
        width="18"
        height="20"
      />
      苏公网安备32058302007276号
    </a>
  </footer>
</template>

<style scoped>
.icp-footer {
  margin-block-start: 1.25rem;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-wrap: wrap;
  gap: 0.375rem 1rem;
  text-align: center;
  font-size: 0.8125rem;
}

.icp-footer a {
  color: var(--ink-soft, #52646b);
  text-decoration: underline;
  text-underline-offset: 0.15em;
}
.public-security-filing {
  display: inline-flex;
  align-items: center;
  gap: 0.375rem;
}
</style>
