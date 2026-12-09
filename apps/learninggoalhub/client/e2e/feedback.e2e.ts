import { expect, test } from "@playwright/test";
import { uniqueName } from "./helpers.ts";

// The development login is never a platform admin, so the list itself is covered by the server test
// (FeedbackIT) and the page's unit test; here a report goes through and the list stays closed.
test("a report sent with the feedback button arrives, and the admin list is closed to others", async ({ page }) => {
  await page.goto("./");
  await page.getByRole("button", { name: "Feedback" }).click();
  const dialog = page.getByRole("dialog", { name: "Report a wish or a bug" });
  await dialog.getByRole("radio", { name: "Bug" }).check();
  await dialog.getByLabel("What happened?").fill(uniqueName("Export bricht ab"));
  await dialog.getByLabel("E-mail for a reply (optional)").fill("lehrende@uni.test");
  await dialog.getByRole("button", { name: "Send" }).click();
  await expect(dialog.getByText("Thank you! Your feedback has arrived.")).toBeVisible();
  await dialog.getByRole("button", { name: "Close" }).click();
  await expect(dialog).toBeHidden();

  await page.goto("./feedback");
  await expect(page.getByText("This page is for platform admins only.")).toBeVisible();
});
