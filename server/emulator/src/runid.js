/** Id da rodada: a data UTC até o minuto (20261129T1840), ordenável como texto. */
export function runId(now) {
  return new Date(now).toISOString().replace(/[-:]/g, '').slice(0, 13);
}
