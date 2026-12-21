# Visit document typefaces

The [Noto Sans regular and bold fonts](https://github.com/notofonts/noto-fonts/tree/ffebf8c1ee449e544955a7e813c54f9b73848eac/hinted/ttf/NotoSans) are bundled unmodified alongside the [SIL Open Font License](src/main/resources/dev/safekin/reports/fonts/OFL.txt). The app embeds each font locally for search and printing.

The adjacent metrics files contain only the signed font bounds, ascender, descender, cap height and printable Unicode to glyph and advance mappings used by the renderer. Regenerate with Python 3 and FontTools 4.69.1 by running `python font_metrics.py` in this directory. The script checks each font digest first. No Python tooling or external font service is used on the phone. If a selected character cannot be represented, the renderer refuses the preview instead of substituting a blank.
