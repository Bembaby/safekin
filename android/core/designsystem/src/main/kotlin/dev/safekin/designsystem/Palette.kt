package dev.safekin.designsystem

import androidx.compose.ui.graphics.Color

/**
 * A home health log, filled in with a pen and marked with a highlighter. The page is the record.
 * The tray is where someone does something. The highlighter means "look here" and never reports
 * a status. The web tokens in web/src/shared/ui/tokens.css carry the same values.
 */
class Palette(
    val page: Color,
    val tray: Color,
    val ink: Color,
    val soft: Color,
    val rule: Color,
    val edge: Color,
    /** Recorded values and actions. The earlier period uses the same pen, pressed lighter. */
    val pen: Color,
    val onPen: Color,
    val before: Color,
    val mark: Color,
    val onMark: Color,
    /** The recent week. Dark uses a neutral, because thin yellow on a dark page turns brown. */
    val band: Color,
    val alert: Color,
    val onAlert: Color
)

val LightPalette =
    Palette(
        page = Color(0xffffffff),
        tray = Color(0xffeef1f6),
        ink = Color(0xff12161f),
        soft = Color(0xff4b5466),
        rule = Color(0xffd0d6e1),
        edge = Color(0xff6a7488),
        pen = Color(0xff1c3fa8),
        onPen = Color(0xffffffff),
        before = Color(0xff6b82c4),
        mark = Color(0xffffe34d),
        onMark = Color(0xff12161f),
        band = Color(0xfffff6c4),
        alert = Color(0xffb3211c),
        onAlert = Color(0xffffffff)
    )

val DarkPalette =
    Palette(
        page = Color(0xff15171c),
        tray = Color(0xff20242c),
        ink = Color(0xfff3f4f6),
        soft = Color(0xffb8bec9),
        rule = Color(0xff3a404c),
        edge = Color(0xff8b93a3),
        pen = Color(0xff9dc0ff),
        onPen = Color(0xff0f1320),
        before = Color(0xff6583bd),
        mark = Color(0xffffe04a),
        onMark = Color(0xff12161f),
        band = Color(0xff2a2f39),
        alert = Color(0xffff9f96),
        onAlert = Color(0xff3b0705)
    )
