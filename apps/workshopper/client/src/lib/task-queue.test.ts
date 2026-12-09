import { describe, expect, it } from "vitest";
import { createLimiter } from "./task-queue";

describe("createLimiter", () => {
  it("runs at most the limit at a time and all tasks in the end", async () => {
    const run = createLimiter(2);
    let active = 0;
    let maxActive = 0;
    const task = (v: number) => () => new Promise<number>(resolve => {
      active++;
      maxActive = Math.max(maxActive, active);
      setTimeout(() => { active--; resolve(v); }, 5);
    });
    const results = await Promise.all([1, 2, 3, 4, 5].map(v => run(task(v))));
    expect(results).toEqual([1, 2, 3, 4, 5]);
    expect(maxActive).toBe(2);
  });

  it("keeps going after a failing task", async () => {
    const run = createLimiter(1);
    const failed = run(() => Promise.reject(new Error("boom")));
    const ok = run(() => Promise.resolve("ok"));
    await expect(failed).rejects.toThrow("boom");
    await expect(ok).resolves.toBe("ok");
  });
});
