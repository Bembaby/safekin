// Both entry points use this artwork. Keep it independent of sessions, storage and app CSS.
/** Five weeks on one page: four earlier rows, one with a missing day, and this week marked. */
export function SheetMark({ className = "mark" }: { className?: string }) {
  return (
    <svg
      className={className}
      aria-hidden="true"
      focusable="false"
      width="40"
      height="40"
      viewBox="0 0 40 40"
    >
      <rect width="40" height="40" rx="8" fill="#1c3fa8" />
      <path
        d="M9 8h22v3.2H9zM9 13.2h12v3.2H9zM25 13.2h6v3.2h-6zM9 18.4h22v3.2H9zM9 23.6h22v3.2H9z"
        fill="#fff"
      />
      <path d="M9 28.8h22V32H9z" fill="#ffe34d" />
    </svg>
  );
}

// In System mode the browser can respond to device changes without a JS listener.
export function syncThemeColor(theme: string) {
  for (const tag of document.querySelectorAll<HTMLMetaElement>('meta[name="theme-color"]')) {
    const dark =
      theme === "Dark" || (theme === "System" && tag.getAttribute("media")?.includes("dark"));
    tag.content = dark ? "#20242c" : "#ffe34d";
  }
}
