// Decorative drawing for the anonymous walkthrough, hidden from assistive technology.

/** A flat, round watch body. The screen content is real HTML layered above it. */
export function WatchCase() {
  return (
    <svg className="watchArt" viewBox="0 0 240 300" aria-hidden="true" focusable="false">
      <path className="strap" d="M74 0h92l8 84H66zM66 216h108l-8 84H74z" />
      <rect className="crown" x="220" y="134" width="12" height="32" rx="4" />
      <circle className="case" cx="120" cy="150" r="106" />
      <circle className="glass" cx="120" cy="150" r="94" />
    </svg>
  );
}
