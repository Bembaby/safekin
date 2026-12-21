import s from "../../shared/ui/Family.module.css";

// An arched window onto one day. The left panes show daylight and a path of steps,
// the right panes show the same hills at night with a lit home. Decorative only.
const glass = "M38 328V150a122 122 0 0 1 244 0v178Z";
const far = "M30 236C52 226 74 218 98 220s42 18 70 20 44-14 70-14 38 4 52 8v104H30Z";
const near = "M30 268c20-8 40-14 62-12s44 20 72 22 58-16 86-16 30 4 40 8v68H30Z";
const front = "M30 306c50-10 100-6 140 2s80-2 120-10v40H30Z";
const road = "M64 330c22-26 54-42 96-52 30-8 54-22 74-34l6 1c-18 13-44 31-74 45-38 16-56 28-66 40Z";
const steps = "M82 330c22-24 50-38 80-46s52-24 74-38";

export function WelcomeArt() {
  return (
    <svg className={s.art} viewBox="0 0 320 362" aria-hidden="true" focusable="false">
      <defs>
        <clipPath id="sk-art-glass">
          <path d={glass} />
        </clipPath>
        <clipPath id="sk-art-day">
          <rect width="160" height="362" />
        </clipPath>
        <clipPath id="sk-art-night">
          <rect x="160" width="160" height="362" />
        </clipPath>
      </defs>
      <g clipPath="url(#sk-art-glass)">
        <g clipPath="url(#sk-art-day)">
          <rect x="30" y="20" width="260" height="320" fill="#dceee6" />
          <g className={s.artSun}>
            <circle cx="100" cy="98" r="52" fill="#f9dcc4" opacity=".4" />
            <circle cx="100" cy="98" r="35" fill="#f8d2b4" opacity=".6" />
            <circle cx="100" cy="98" r="21" fill="#f2a774" />
          </g>
          <path d={far} fill="#a9d4c6" />
          <path d={near} fill="#5fa594" />
          <path d={front} fill="#2f7f71" />
          <path d={road} fill="#f4e9d8" />
          <path
            d={steps}
            fill="none"
            stroke="#2f7f71"
            strokeWidth="3.2"
            strokeLinecap="round"
            strokeDasharray="0.1 9"
          />
        </g>
        <g clipPath="url(#sk-art-night)">
          <rect x="30" y="20" width="260" height="320" fill="#123b44" />
          <g fill="#f5e3c3">
            <circle cx="186" cy="64" r="1.6" />
            <circle cx="252" cy="70" r="1.8" />
            <circle cx="212" cy="124" r="1.3" />
            <circle cx="270" cy="132" r="1.4" />
            <circle cx="196" cy="182" r="1.2" />
            <circle cx="276" cy="190" r="1.3" />
            <path d="m246 153 1.6 5.4 5.4 1.6-5.4 1.6-1.6 5.4-1.6-5.4-5.4-1.6 5.4-1.6Z" />
            <circle cx="222" cy="94" r="18" />
          </g>
          <circle cx="230.5" cy="87" r="16" fill="#123b44" />
          <path d={far} fill="#22585a" />
          <path d={near} fill="#17474a" />
          <path d={front} fill="#0f3638" />
          <path d={road} fill="#2a5856" />
          <path
            d={steps}
            fill="none"
            stroke="#3f7570"
            strokeWidth="3.2"
            strokeLinecap="round"
            strokeDasharray="0.1 9"
          />
          <path d="M246 222v-12h5v12ZM221 227l19-18 19 18-4 1v17h-30v-17Z" fill="#0a2b2d" />
          <rect className={s.artLamp} x="236" y="230" width="8" height="8" rx="1" fill="#f2a774" />
        </g>
      </g>
      <path d={glass} fill="none" stroke="#04191a" strokeOpacity=".28" strokeWidth="3" />
      <g fill="#eee7db">
        <path
          fillRule="evenodd"
          d="M28 338V150a132 132 0 0 1 264 0v188Zm10-10h244V150a122 122 0 0 0-244 0Z"
        />
        <rect x="156" y="24" width="8" height="306" />
        <rect x="36" y="146" width="248" height="8" />
        <rect x="14" y="334" width="292" height="14" rx="3" />
      </g>
      <rect x="22" y="348" width="276" height="6" rx="2" fill="#04191a" opacity=".3" />
    </svg>
  );
}
