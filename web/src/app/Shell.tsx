import { useEffect, useRef, useState, type ReactNode } from "react";
import { NavLink, useLocation } from "react-router";
import { Brand, Footnote } from "../shared/ui/Brand";
import { syncThemeColor } from "../shared/ui/Identity";
import { shortId } from "../shared/ui/format";
import { useSession } from "./session";
import s from "../shared/ui/Family.module.css";
const pages = [
  ["overview", "Overview"],
  ["history", "History"],
  ["family", "Family"],
  ["access", "Access"],
  ["account", "Account"],
] as const;
const themes = ["System", "Light", "Dark"];

// The theme is the only stored preference. It holds no account or health information.
function savedTheme() {
  try {
    const value = localStorage.getItem("sk.theme");
    return value && themes.includes(value) ? value : "System";
  } catch {
    return "System";
  }
}
// Apply the preference to the whole document so sign-in and lock screens match the shell.
function applyTheme(theme: string) {
  document.documentElement.dataset.scheme = theme;
  syncThemeColor(theme);
}
if (typeof document !== "undefined") applyTheme(savedTheme());

export function Shell({
  children,
  locked,
  lock,
}: {
  children: ReactNode;
  locked: boolean;
  lock: () => void;
}) {
  const { user, end } = useSession();
  const location = useLocation();
  const main = useRef<HTMLElement>(null);
  const previous = useRef(location.pathname);
  const [theme, choose] = useState(savedTheme);
  useEffect(() => applyTheme(theme), [theme]);
  useEffect(() => {
    const content = main.current;
    const navigated = previous.current !== location.pathname;
    previous.current = location.pathname;
    window.scrollTo(0, 0);
    content?.focus({ preventScroll: true });
    if (navigated && content && content.getBoundingClientRect().top > window.innerHeight / 3)
      content.scrollIntoView({ block: "start" });
  }, [location.pathname]);
  const title = pages.find(([page]) => "/" + page === location.pathname)?.[1];
  return (
    <div className={s.layout}>
      <a
        className={s.skip}
        href="#main"
        onClick={(e) => {
          e.preventDefault();
          main.current?.focus();
        }}
      >
        Skip to main content
      </a>
      <header>
        <div className={s.strip}>
          <strong>Synthetic trial</strong>
          <span>
            Test account <strong>{shortId(user.accountId)}</strong>
          </span>
        </div>
        <div className={s.bar}>
          <Brand area="Family view" />
          <nav aria-label="Family navigation">
            {pages
              .filter(([page]) => !locked || ["family", "account"].includes(page))
              .map(([path, label]) => (
                <NavLink
                  key={path}
                  to={"/" + path}
                  className={({ isActive }) => (isActive ? s.selected : undefined)}
                >
                  {label}
                </NavLink>
              ))}
          </nav>
          <div className={s.actions}>
            {!locked && (
              <button className={s.linkButton} onClick={lock}>
                Lock
              </button>
            )}
            <button className={s.secondary} onClick={() => end(true)}>
              Sign out
            </button>
          </div>
        </div>
      </header>
      <main ref={main} id="main" tabIndex={-1} className={s.main}>
        {(!locked || location.pathname === "/account") && <h1>{title}</h1>}
        {children}
      </main>
      <footer className={s.foot}>
        <Footnote />
        <label>
          Theme
          <select
            value={theme}
            onChange={(e) => {
              choose(e.target.value);
              try {
                localStorage.setItem("sk.theme", e.target.value);
              } catch {
                /* Display setting is optional. */
              }
            }}
          >
            {themes.map((item) => (
              <option key={item}>{item}</option>
            ))}
          </select>
        </label>
      </footer>
    </div>
  );
}
