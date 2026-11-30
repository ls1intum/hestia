import { expect, test } from "@playwright/test";
import { uniqueName } from "./helpers.ts";

// The development login is a platform admin, so the same user sends a report and closes it.
test("a report sent with the feedback button shows up in the admin list and can be closed", async ({ page }) => {
  const text = uniqueName("Bitte einen Export als CSV");
  await page.goto("./");
  await page.getByRole("button", { name: "Feedback" }).click();
  const dialog = page.getByRole("dialog", { name: "Wunsch oder Fehler melden" });
  await dialog.getByLabel("Was wünschen Sie sich?").fill(text);
  await dialog.getByLabel("E-Mail für eine Antwort (optional)").fill("lehrende@uni.test");
  await dialog.getByRole("button", { name: "Senden" }).click();
  await expect(dialog.getByText("Danke! Ihre Rückmeldung ist angekommen.")).toBeVisible();
  await dialog.getByRole("button", { name: "Schließen" }).click();

  await page.goto("./feedback");
  const report = page.getByRole("listitem").filter({ hasText: text });
  await expect(report).toContainText("LearningGoalHub");
  await expect(report).toContainText("/learninggoalhub/");
  await expect(report.getByRole("link", { name: "lehrende@uni.test" })).toBeVisible();
  await report.getByRole("button", { name: "Erledigt" }).click();
  await expect(report).toBeHidden();

  await page.getByLabel("Status").selectOption({ label: "Erledigt" });
  await expect(report).toBeVisible();
  await expect(report.getByRole("link", { name: "lehrende@uni.test" })).toHaveCount(0);
});
