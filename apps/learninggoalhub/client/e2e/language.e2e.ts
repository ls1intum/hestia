import { expect, test } from "@playwright/test";

// The other suites start with English chosen (playwright.config.ts); this one starts like a first
// visit, with nothing stored.
test.use({ storageState: { cookies: [], origins: [] } });

test("the UI is German by default, and the choice of English is kept", async ({ page }) => {
  await page.goto("./");
  await expect(page.locator("html")).toHaveAttribute("lang", "de");
  const legal = page.getByRole("navigation", { name: "Rechtliches" });
  await expect(legal.getByRole("link", { name: "Impressum" })).toBeVisible();

  await page.getByRole("group", { name: "Sprache" }).getByRole("button", { name: "EN" }).click();
  await expect(page.locator("html")).toHaveAttribute("lang", "en");
  await expect(page.getByRole("navigation", { name: "Legal" }).getByRole("link", { name: "Imprint" })).toBeVisible();

  // The key the landing page and the other apps share, so the choice carries over to them.
  expect(await page.evaluate(`localStorage.getItem("hestia-language")`)).toBe("en");
  await page.reload();
  await expect(page.getByRole("group", { name: "Language" }).getByRole("button", { name: "EN" })).toHaveAttribute(
    "aria-pressed",
    "true",
  );
});
