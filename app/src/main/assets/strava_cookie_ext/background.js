async function sendStravaCookies() {
  try {
    const cookies = await browser.cookies.getAll({ domain: "strava.com" });
    const header = cookies.map(c => `${c.name}=${c.value}`).join("; ");
    if (header) {
      await browser.runtime.sendNativeMessage("grupetto", {
        type: "cookies",
        cookieHeader: header
      });
    }
  } catch (e) {
    console.error("StravaCookieExt error:", e);
  }
}

browser.cookies.onChanged.addListener((changeInfo) => {
  if (
    changeInfo.cookie &&
    changeInfo.cookie.domain &&
    changeInfo.cookie.domain.includes("strava.com") &&
    !changeInfo.removed
  ) {
    sendStravaCookies();
  }
});

// Poll every 2s so already-logged-in sessions and Activity re-opens always sync
setInterval(sendStravaCookies, 2000);
sendStravaCookies();
