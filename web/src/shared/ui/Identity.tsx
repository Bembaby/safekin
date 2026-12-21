// Both entry points use this artwork. Keep it independent of sessions, storage and app CSS.
export function WindowMark({ className = "mark" }: { className?: string }) {
  return (
    <svg
      className={className}
      aria-hidden="true"
      focusable="false"
      width="42"
      height="42"
      viewBox="0 0 42 42"
      fill="none"
    >
      <path
        d="M11 33.5V20a10 10 0 0 1 20 0v13.5M6.5 33.5h29"
        stroke="currentColor"
        strokeWidth="2.6"
        strokeLinecap="round"
      />
      <circle cx="21" cy="26.5" r="4.75" fill="#f2a774" />
    </svg>
  );
}

// In System mode the browser can respond to device changes without a JS listener.
export function syncThemeColor(theme: string) {
  for (const tag of document.querySelectorAll<HTMLMetaElement>('meta[name="theme-color"]')) {
    const dark =
      theme === "Dark" || (theme === "System" && tag.getAttribute("media")?.includes("dark"));
    tag.content = dark ? "#0c1214" : "#0d3537";
  }
}
