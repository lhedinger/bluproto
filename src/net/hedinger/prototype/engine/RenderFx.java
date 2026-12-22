package net.hedinger.prototype.engine;

import java.awt.image.BufferedImage;

/**
 * Global render-style toggles and post-processing. Kept separate so the pixel
 * ground and the CRT overlay can be flipped at runtime (or per snapshot) without
 * threading a config object through the whole render path.
 */
public final class RenderFx {

	/** Low-res palette + dithered pixel ground (vs the smooth GroundTextures). */
	public static boolean pixelGround = true;
	/** CRT post-process (scanlines + vignette) over the finished frame. */
	public static boolean crt = false;
	/** Draw the scenario debug overlay (heading arrows, labels, glyphs). */
	public static boolean debugOverlay = true;
	/** Draw the decorative tall grass and shrubs on fertile tiles. Off for
	 *  behaviour-test rendering, where they would only clutter the subject. */
	public static boolean foliage = true;
	/** Draw the live tall-grass tufts (the blades that part around walkers).
	 *  The desktop view keeps them; the server's chunk bake turns them off,
	 *  because they read live vegetation — the web client shows growth and
	 *  depletion through its vegetation sprite layer instead, and a bake must
	 *  be a pure function of the terrain. */
	public static boolean grassTufts = true;
	/** Memoise rendered creature sprites (vs redrawing every entity each frame). */
	public static boolean cacheSprites = true;
		/** Render holes as translucent pits, so the layer beneath shows through. */
	public static boolean holeTranslucent = true;
	/** Opacity of the flat black veil over a pit's interior (0 clear .. 1
	 * solid dark): the floor below reads through the whole opening at
	 * {@code 1 - holeDepth} brightness, one continuous window rather than a
	 * scatter of specks. At 0.7 the floor arrives at 30%: dim enough to read
	 * as a storey down, whole enough that the parallax slide reads as a place.
	 * Only pits with a level under them show anything at all — see
	 * {@code Grid.pitFloor}. */
	public static double holeDepth = 0.7;
	/** The same veil for the sky's openings, seen from above the ground. A pit
	 * in rock hides the storey below in its own shadow, but the sky is open air
	 * under daylight: the surface seen from above should still read as the
	 * surface, only further off. What each storey of open air takes off the
	 * light of the ground seen through it: from {@code d} storeys up the ground reads at
	 * {@code 1 - skyStep * d}, a straight line. The veils stack -- each level
	 * the eye looks through lays its own over the view -- so each level's veil
	 * is the share that keeps the product on that line ({@link #skyVeil}). One
	 * flat 0.35 a level compounded instead: 65% a storey up, 27%
	 * three up, which read as night. */
	public static double skyStep = 0.12;

	/** The veil over the open air of the level {@code d} storeys above the
	 *  ground: the share of what is left that one more storey takes. */
	public static double skyVeil(int d) {
		if (d <= 0) {
			return 0;
		}
		double below = 1 - skyStep * (d - 1), here = Math.max(0, 1 - skyStep * d);
		return below <= 0 ? 1 : 1 - here / below;
	}

	private RenderFx() {
	}

	/** Scanline + vignette pass over a finished frame; a toggleable overlay. */
	public static void crt(BufferedImage img) {
		int w = img.getWidth(), h = img.getHeight();
		double cx = w / 2.0, cy = h / 2.0, rmax = Math.sqrt(cx * cx + cy * cy);
		for (int y = 0; y < h; y++) {
			double scan = (y % 3 == 0) ? 0.82 : 1.0;
			for (int x = 0; x < w; x++) {
				double dx = (x - cx) / rmax, dy = (y - cy) / rmax;
				double f = scan * (1.0 - 0.45 * (dx * dx + dy * dy));
				int rgb = img.getRGB(x, y);
				img.setRGB(x, y, (cl((int) (((rgb >> 16) & 255) * f)) << 16)
						| (cl((int) (((rgb >> 8) & 255) * f)) << 8) | cl((int) ((rgb & 255) * f)));
			}
		}
	}

	private static int cl(int v) {
		return v < 0 ? 0 : (v > 255 ? 255 : v);
	}
}
