"""Rebuild the bundled advance and character maps using FontTools 4.69.1."""
from hashlib import sha256
from pathlib import Path
from struct import pack
from fontTools.ttLib import TTFont

fonts = Path(__file__).parent / "src/main/resources/dev/safekin/reports/fonts"
for kind, digest in {
    "Regular": "b85c38ecea8a7cfb39c24e395a4007474fa5a4fc864f6ee33309eb4948d232d5",
    "Bold": "c976e4b1b99edc88775377fcc21692ca4bfa46b6d6ca6522bfda505b28ff9d6a",
}.items():
    path = fonts / f"NotoSans-{kind}.ttf"
    if sha256(path.read_bytes()).hexdigest() != digest:
        raise ValueError("Unexpected font revision")
    with TTFont(path) as font, path.with_suffix(".metrics").open("wb") as output:
        head, os2 = font["head"], font["OS/2"]
        assert head.unitsPerEm == 1000
        output.write(pack(">7h", head.xMin, head.yMin, head.xMax, head.yMax,
                          os2.sTypoAscender, os2.sTypoDescender, os2.sCapHeight))
        for code, name in sorted(font.getBestCmap().items()):
            if code <= 65535 and chr(code).isprintable():
                output.write(pack(">3H", code, font.getGlyphID(name), font["hmtx"][name][0]))
