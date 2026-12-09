// ── Running async tasks with a concurrency limit ──────────────────────

/**
 * Returns a function that runs tasks with at most `limit` of them at a time, in the order they were
 * added. Used for the per-goal AI checks, so pasting many goals doesn't fire all requests at once
 * (the gateway answers bursts with 429 and every check then takes longer).
 */
export function createLimiter(limit: number) {
  let running = 0;
  const waiting: (() => void)[] = [];

  const next = () => {
    if (running >= limit) return;
    const start = waiting.shift();
    if (start) start();
  };

  return function run<T>(task: () => Promise<T>): Promise<T> {
    return new Promise<T>((resolve, reject) => {
      waiting.push(() => {
        running++;
        task().then(resolve, reject).finally(() => {
          running--;
          next();
        });
      });
      next();
    });
  };
}
