# App typefaces

Both files are bundled unmodified from Google Fonts. The app never contacts a font service.

| File | Source | SHA-256 |
| --- | --- | --- |
| `radio_canada.ttf` | [Radio Canada variable font](https://github.com/google/fonts/tree/a37ca70463e7e12ceb78a9c94f421f877bd29258/ofl/radiocanada) | `54918d2c5fadb4436e8fd304f97fa0c7bc7a5d504e9a37773fb4df0f33d42056` |
| `atkinson_mono.ttf` | [Atkinson Hyperlegible Mono variable font](https://github.com/google/fonts/tree/3a0be2fdd3252b377a0851f0ba01c3609f99b7ab/ofl/atkinsonhyperlegiblemono) | `5ce8b1698d1ded7dff2178c1a3ad159470085a58ea239e8b2cb88f4fb4a6f646` |

Radio Canada sets everything except codes. Its zero is plain, so a value such as 3,800 never looks struck out. Atkinson Hyperlegible Mono sets pairing codes and file rows, where a slashed zero cannot pass for the letter O.

Each typeface uses the SIL Open Font License. See the [Radio Canada license](src/main/resources/dev/safekin/designsystem/fonts/radio-canada-OFL.txt) and the [Atkinson Hyperlegible Mono license](src/main/resources/dev/safekin/designsystem/fonts/atkinson-hyperlegible-mono-OFL.txt).
