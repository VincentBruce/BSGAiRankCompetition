const TID_PATTERN = /^tid-999-[0-9a-f]{32}$/;

export function createTid(): string {
  const bytes = new Uint8Array(16);
  globalThis.crypto.getRandomValues(bytes);

  const suffix = Array.from(bytes, (byte) =>
    byte.toString(16).padStart(2, '0'),
  ).join('');

  return `tid-999-${suffix}`;
}

export function isValidTid(value: string | null | undefined): value is string {
  return typeof value === 'string' && TID_PATTERN.test(value);
}
