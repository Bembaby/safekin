import { useEffect, useRef, useState, type ReactNode } from "react";
import {
  ChartNoAxesColumn,
  House,
  LockKeyhole,
  LogOut,
  ShieldCheck,
  UserRoundCog,
  UsersRound,
} from "lucide-react";
import { NavLink, useLocation } from "react-router";
import { Brand, Footnote } from "../shared/ui/Brand";
import { syncThemeColor } from "../shared/ui/Identity";
import { shortId } from "../shared/ui/format";
import { useSession } from "./session";
import s from "../shared/ui/Family.module.css";
const pages = [
  ["overview", "Overview", House],
  ["history", "History", ChartNoAxesColumn],
  ["family", "Family", UsersRound],
  ["access", "Access", ShieldCheck],
  ["account", "Account", UserRoundCog],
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
    <div className={s.layout} data-scheme={theme}>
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
      <aside className={s.sidebar}>
        <Brand area="Family view" />
        <nav aria-label="Family navigation">
          {pages
            .filter(([page]) => !locked || ["family", "account"].includes(page))
            .map(([path, label, Icon]) => (
              <NavLink
                key={path}
                to={"/" + path}
                className={({ isActive }) => (isActive ? s.selected : undefined)}
              >
                <Icon size={21} aria-hidden />
                {label}
              </NavLink>
            ))}
        </nav>
        <div className={s.sideEnd}>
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
              <option>System</option>
              <option>Light</option>
              <option>Dark</option>
            </select>
          </label>
          <p>
            Test account <strong>{shortId(user.accountId)}</strong>
          </p>
        </div>
      </aside>
      <div className={s.content}>
        <header className={s.topbar}>
          <span className={s.trial}>Synthetic trial</span>
          <div className={s.actions}>
            {!locked && (
              <button className={s.linkButton} onClick={lock}>
                <LockKeyhole size={17} aria-hidden />
                Lock
              </button>
            )}
            <button className={s.secondary} onClick={() => end(true)}>
              <LogOut aria-hidden size={17} />
              Sign out
            </button>
          </div>
        </header>
        <main ref={main} id="main" tabIndex={-1} className={s.main}>
          {(!locked || location.pathname === "/account") && <h1>{title}</h1>}
          {children}
        </main>
        <Footnote />
      </div>
    </div>
  );
}
