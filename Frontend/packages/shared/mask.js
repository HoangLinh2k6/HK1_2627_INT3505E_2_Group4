// Mask sensitive identifiers for applicant/owner display, keeping only the last 3 characters.
export function maskSensitiveLast3(value) {
  if (value === null || value === undefined) return 'Chưa cung cấp';
  const trimmed = String(value).trim();
  if (!trimmed) return 'Chưa cung cấp';
  const trailing = trimmed.slice(-3);
  if (trimmed.length <= 3 || /^\*+$/.test(trailing)) return '****';
  return `****${trailing}`;
}
