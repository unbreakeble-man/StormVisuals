package dev.stormvisuals.client.render.font;

import dev.stormvisuals.client.render.Color4;

import java.util.List;

/**
 * Synthesizes crisp MTSDF Polish diacritic glyphs (ą ć ę ł ń ó ś ź ż and uppercase)
 * on top of existing Quicksand atlas glyphs so Polish renders cleanly without '?' fallbacks
 * and without requiring atlas texture regeneration.
 */
public final class MsdfCompositeGlyphs {
	public static final int MARK_NONE = 0;
	public static final int MARK_ACUTE = 1;   // ć ń ó ś ź Ć Ń Ó Ś Ź  (mirrored '`')
	public static final int MARK_DOT = 2;     // ż Ż                  ('.')
	public static final int MARK_OGONEK = 3;  // ą ę Ą Ę              (mirrored ',')
	public static final int MARK_STROKE = 4;  // ł Ł                  (mirrored '`')

	private MsdfCompositeGlyphs() {
	}

	/** Maps a Polish diacritic codepoint to its ASCII base letter, or returns {@code cp} unchanged. */
	public static int baseCodePoint(int cp) {
		return switch (cp) {
			case 'ą' -> 'a';
			case 'ć' -> 'c';
			case 'ę' -> 'e';
			case 'ł' -> 'l';
			case 'ń' -> 'n';
			case 'ó' -> 'o';
			case 'ś' -> 's';
			case 'ź', 'ż' -> 'z';
			case 'Ą' -> 'A';
			case 'Ć' -> 'C';
			case 'Ę' -> 'E';
			case 'Ł' -> 'L';
			case 'Ń' -> 'N';
			case 'Ó' -> 'O';
			case 'Ś' -> 'S';
			case 'Ź', 'Ż' -> 'Z';
			default -> cp;
		};
	}

	public static int markType(int cp) {
		return switch (cp) {
			case 'ć', 'ń', 'ó', 'ś', 'ź', 'Ć', 'Ń', 'Ó', 'Ś', 'Ź' -> MARK_ACUTE;
			case 'ż', 'Ż' -> MARK_DOT;
			case 'ą', 'ę', 'Ą', 'Ę' -> MARK_OGONEK;
			case 'ł', 'Ł' -> MARK_STROKE;
			default -> MARK_NONE;
		};
	}

	public static int markSourceCodePoint(int cp) {
		return switch (markType(cp)) {
			case MARK_ACUTE, MARK_STROKE -> '`'; // 96 — mirrored horizontally gives acute / diagonal stroke
			case MARK_DOT -> '.';                // 46 — native Quicksand rounded dot
			case MARK_OGONEK -> ',';             // 44 — mirrored horizontally gives curved right ogonek
			default -> 0;
		};
	}

	/** Appends the composite diacritic quad for {@link MsdfFont#drawGradient}. */
	public static void appendGradientMark(
		List<MsdfTextRenderState.GlyphQuad> quads,
		int cp,
		float cursorX, float baselineY, float size,
		float basePL, float basePT, float basePR, float basePB,
		float markPL, float markPT, float markPR, float markPB,
		float markU0, float markV0, float markU1, float markV1,
		float textStartX, float totalW,
		boolean hasGrad, int leftArgb, int rightArgb, Color4 cL, Color4 cR
	) {
		float[] box = computeMarkBox(cp, cursorX, baselineY, size, basePL, basePT, basePR, basePB, markPL, markPT, markPR, markPB);
		if (box == null) return;

		float gx0 = box[0];
		float gy0 = box[1];
		float gx1 = box[2];
		float gy1 = box[3];
		boolean mirrorU = box[4] > 0.5f;

		float u0 = mirrorU ? markU1 : markU0;
		float u1 = mirrorU ? markU0 : markU1;

		int colL = leftArgb;
		int colR = rightArgb;
		if (hasGrad) {
			float t0 = Math.clamp((gx0 - textStartX) / totalW, 0f, 1f);
			float t1 = Math.clamp((gx1 - textStartX) / totalW, 0f, 1f);
			colL = Color4.lerp(cL, cR, t0).toArgb();
			colR = Color4.lerp(cL, cR, t1).toArgb();
		}

		quads.add(new MsdfTextRenderState.GlyphQuad(gx0, gy0, gx1, gy1, u0, markV0, u1, markV1, colL, colR));
	}

	/** Appends the composite diacritic quad for {@link MsdfFont#drawClippedFade}. */
	public static void appendClippedMark(
		List<MsdfTextRenderState.GlyphQuad> quads,
		int cp,
		float cursorX, float baselineY, float size,
		float basePL, float basePT, float basePR, float basePB,
		float markPL, float markPT, float markPR, float markPB,
		float markU0, float markV0, float markU1, float markV1,
		Color4 baseColor,
		float clipLeft, float clipRight, float fw,
		float leftFadeStrength, float rightFadeStrength
	) {
		float[] box = computeMarkBox(cp, cursorX, baselineY, size, basePL, basePT, basePR, basePB, markPL, markPT, markPR, markPB);
		if (box == null) return;

		float gx0 = box[0];
		float gy0 = box[1];
		float gx1 = box[2];
		float gy1 = box[3];
		boolean mirrorU = box[4] > 0.5f;

		float u0 = mirrorU ? markU1 : markU0;
		float u1 = mirrorU ? markU0 : markU1;
		MsdfTextLayout.appendClippedQuad(
			quads, gx0, gy0, gx1, gy1, u0, markV0, u1, markV1,
			baseColor, clipLeft, clipRight, fw, leftFadeStrength, rightFadeStrength
		);
	}

	/**
	 * Computes screen-space quad {@code [gx0, gy0, gx1, gy1, mirrorU]} for a Polish diacritic
	 * relative to the base letter's plane bounds in em units.
	 */
	private static float[] computeMarkBox(
		int cp,
		float cursorX, float baselineY, float size,
		float basePL, float basePT, float basePR, float basePB,
		float markPL, float markPT, float markPR, float markPB
	) {
		int type = markType(cp);
		if (type == MARK_NONE) return null;

		float markW = Math.max(0.01f, markPR - markPL);
		float markH = Math.max(0.01f, markPB - markPT);
		float baseMidX = (basePL + basePR) * 0.5f;
		boolean upper = Character.isUpperCase(cp);

		float cx;
		float cy;
		float scaleX;
		float scaleY;
		float mirrorU = 0f;

		switch (type) {
			case MARK_ACUTE -> {
				scaleX = upper ? 0.80f : 0.84f;
				scaleY = upper ? 0.78f : 0.84f;
				cx = baseMidX + 0.02f;
				// Place right above base letter top (basePT includes ~0.07 em MTSDF padding)
				cy = upper ? (basePT - 0.11f) : (basePT - 0.10f);
				mirrorU = 1f;
			}
			case MARK_DOT -> {
				scaleX = 0.82f;
				scaleY = 0.82f;
				cx = baseMidX;
				cy = upper ? (basePT - 0.11f) : (basePT - 0.11f);
			}
			case MARK_OGONEK -> {
				scaleX = upper ? 0.74f : 0.72f;
				scaleY = upper ? 0.74f : 0.72f;
				if (cp == 'ą') {
					cx = basePR - 0.11f;
				} else if (cp == 'ę') {
					cx = basePL + (basePR - basePL) * 0.57f;
				} else if (cp == 'Ą') {
					cx = basePR - 0.12f;
				} else { // Ę
					cx = basePR - 0.11f;
				}
				cy = 0.075f;
				mirrorU = 1f;
			}
			case MARK_STROKE -> {
				scaleX = upper ? 0.96f : 0.88f;
				scaleY = upper ? 0.80f : 0.78f;
				cx = upper ? (basePL + 0.14f) : baseMidX;
				cy = upper ? -0.42f : -0.44f;
				mirrorU = 1f;
			}
			default -> {
				return null;
			}
		}

		float hw = (markW * scaleX) * 0.5f;
		float hh = (markH * scaleY) * 0.5f;
		float gx0 = cursorX + (cx - hw) * size;
		float gx1 = cursorX + (cx + hw) * size;
		float gy0 = baselineY + (cy - hh) * size;
		float gy1 = baselineY + (cy + hh) * size;
		return new float[] { gx0, gy0, gx1, gy1, mirrorU };
	}
}
