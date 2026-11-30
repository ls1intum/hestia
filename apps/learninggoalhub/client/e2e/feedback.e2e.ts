import { expect, test } from "@playwright/test";
import { uniqueName } from "./helpers.ts";

// The development login is never a platform admin, so the list itself is covered by the server test
// (FeedbackIT) and the page's unit test; here a report goes through and the list stays closed.
test("a report sent with the feedback button arrives, and the admin list is closed to others", async ({ page }) => {
  await page.goto("./");
  await page.getByRole("button", { name: "Feedback" }).click();
  const dialog = page.getByRole("dialog", { name: "Wunsch oder Fehler melden" });
  await dialog.getByRole("radio", { name: "Fehler" }).check();
  await dialog.getByLabel("Was ist passiert?").fill(uniqueName("Export bricht ab"));
  await dialog.getByLabel("E-Mail für eine Antwort (optional)").fill("lehrende@uni.test");
  await dialog.getByRole("button", { name: "Senden" }).click();
  await expect(dialog.getByText("Danke! Ihre Rückmeldung ist angekommen.")).toBeVisible();
  await dialog.getByRole("button", { name: "Schließen" }).click();
  await expect(dialog).toBeHidden();

  await page.goto("./feedback");
  await expect(page.getByText("Diese Seite ist nur für Plattform-Admins.")).toBeVisible();
});
