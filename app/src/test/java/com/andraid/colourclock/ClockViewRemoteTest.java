package com.andraid.colourclock;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TestName;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Calendar;
import java.util.concurrent.TimeUnit;

/**
 * A television has no finger, so the D-pad has to move a pointer that is actually drawn, and Centre
 * has to do what a tap would. These drive ClockView with real KeyEvents and then check the ring
 * lands on the pixels where the control it stands for is drawn.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
// Legacy mode records canvas calls but never writes pixels, so nothing here would be verifiable.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ClockViewRemoteTest {

    private static final int PORTRAIT_W = 1080;
    private static final int PORTRAIT_H = 2340;
    private static final int TV_W = 1920;
    private static final int TV_H = 1080;
    private static final float DENSITY = 2.625f; // the 420dpi qualifier used below

    private static final int SHADE = 24;  // slack for the -155deg overlay, which is 7% black
    private static final int PAGE = 0xFFFFFFFF;

    @Rule
    public TestName name = new TestName();

    @Test
    @Config(qualifiers = "w411dp-h914dp-port-notnight-420dpi")
    public void thePointerWalksTheScreenInOrder() throws Exception {
        Fixture f = new Fixture(PORTRAIT_W, PORTRAIT_H);
        assertEquals(ClockView.FOCUS_NONE, f.view.getFocus());
        // The order is the order the screen reads: three discs, then the two capsules.
        int[] order = {ClockView.HIT_MENU, ClockView.HIT_SIZE, ClockView.HIT_INFO,
                ClockView.HIT_TIME, ClockView.HIT_COLOUR};
        for (int hit : order) {
            key(f.view, KeyEvent.KEYCODE_DPAD_DOWN);
            assertEquals(hit, f.view.getFocus());
        }
        key(f.view, KeyEvent.KEYCODE_DPAD_DOWN);
        assertEquals("the walk never wraps", ClockView.HIT_MENU, f.view.getFocus());
        key(f.view, KeyEvent.KEYCODE_DPAD_UP);
        assertEquals(ClockView.HIT_COLOUR, f.view.getFocus());
    }

    /** In ring mode the capsule row is gone, so the remote must not be able to park on it. */
    @Test
    @Config(qualifiers = "w411dp-h914dp-port-notnight-420dpi")
    public void theRingModeOffersOnlyTheHeader() throws Exception {
        Fixture f = new Fixture(PORTRAIT_W, PORTRAIT_H, ClockView.STYLE_RING);
        key(f.view, KeyEvent.KEYCODE_DPAD_DOWN);
        assertEquals(ClockView.HIT_MENU, f.view.getFocus());
        key(f.view, KeyEvent.KEYCODE_DPAD_DOWN);
        assertEquals(ClockView.HIT_SIZE, f.view.getFocus());
        key(f.view, KeyEvent.KEYCODE_DPAD_DOWN);
        assertEquals(ClockView.HIT_INFO, f.view.getFocus());
        key(f.view, KeyEvent.KEYCODE_DPAD_DOWN);
        assertEquals("a capsule the view never draws", ClockView.HIT_MENU, f.view.getFocus());
    }

    @Test
    @Config(qualifiers = "w411dp-h914dp-port-notnight-420dpi")
    public void theRingAppearsOnlyForARemote() throws Exception {
        Fixture f = new Fixture(PORTRAIT_W, PORTRAIT_H);
        float cx = menuCentreX(PORTRAIT_W);
        float cy = headerCentreY(PORTRAIT_W);
        f.draw();
        assertEquals("a finger was handed a cursor", 0, topRingInk(f, cx, cy));

        key(f.view, KeyEvent.KEYCODE_DPAD_DOWN);
        assertTrue(f.view.showsRing());
        f.draw();
        assertTrue("the pointer has no ring: " + topRingInk(f, cx, cy), topRingInk(f, cx, cy) > 20);
        save(f.bitmap);

        // Touch is its own pointer, so the ring steps back out and does not follow the finger.
        tap(f.view, cx, cy);
        f.settle();
        f.draw();
        assertFalse(f.view.showsRing());
        assertEquals(0, topRingInk(f, cx, cy));
    }

    @Test
    @Config(qualifiers = "w411dp-h914dp-port-notnight-420dpi")
    public void centreOpensTheMenuAndHandsOverThePointer() throws Exception {
        Fixture f = new Fixture(PORTRAIT_W, PORTRAIT_H);
        key(f.view, KeyEvent.KEYCODE_DPAD_DOWN);
        key(f.view, KeyEvent.KEYCODE_DPAD_CENTER);
        assertTrue("centre never opened the menu", f.view.isMenuOpen());
        assertEquals(ClockView.HIT_STYLE_RING, f.view.getFocus());
        assertFalse("the pointer stayed on the disc", f.view.getFocus() == ClockView.HIT_MENU);

        f.settle();
        f.draw();
        assertTrue("no ring on the first row", sideRingInk(f, ringRowCentreY(PORTRAIT_W)) > 4);
        assertEquals("the ring followed both rows", 0, sideRingInk(f, hexRowCentreY(PORTRAIT_W)));
        save(f.bitmap);
    }

    @Test
    @Config(qualifiers = "w411dp-h914dp-port-notnight-420dpi")
    public void centrePicksTheOtherColourSource() throws Exception {
        Fixture f = new Fixture(PORTRAIT_W, PORTRAIT_H, ClockView.STYLE_RING);
        key(f.view, KeyEvent.KEYCODE_MENU);
        assertEquals("menu opens with the pointer on the current source",
                ClockView.HIT_STYLE_RING, f.view.getFocus());
        key(f.view, KeyEvent.KEYCODE_DPAD_DOWN);
        assertEquals(ClockView.HIT_STYLE_HEX, f.view.getFocus());
        f.settle();
        f.draw();
        assertTrue("no ring on the six-digit row", sideRingInk(f, hexRowCentreY(PORTRAIT_W)) > 4);

        key(f.view, KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(ClockView.STYLE_HEX, f.view.getStyle());
        assertFalse("the card stayed open", f.view.isMenuOpen());
        // The pointer goes back to the disc it came in through, not into the closed card.
        assertEquals(ClockView.HIT_MENU, f.view.getFocus());
        f.settle();
        f.draw();
        assertEquals("a ring left behind in the closed card", 0,
                sideRingInk(f, hexRowCentreY(PORTRAIT_W)));
        assertReadoutDrawn(f);
        save(f.bitmap);
    }

    @Test
    @Config(qualifiers = "w411dp-h914dp-port-notnight-420dpi")
    public void theTrackStepsOneStopPerKey() throws Exception {
        Fixture f = new Fixture(PORTRAIT_W, PORTRAIT_H, ClockView.STYLE_RING);
        assertEquals(ClockView.PERIOD_DEFAULT, f.view.getPeriodMinutes());
        key(f.view, KeyEvent.KEYCODE_MENU);
        key(f.view, KeyEvent.KEYCODE_DPAD_DOWN);
        key(f.view, KeyEvent.KEYCODE_DPAD_DOWN);
        assertEquals(ClockView.HIT_PERIOD, f.view.getFocus());

        key(f.view, KeyEvent.KEYCODE_DPAD_RIGHT);
        assertEquals("one step is 60 -> 90", 90, f.view.getPeriodMinutes());
        key(f.view, KeyEvent.KEYCODE_DPAD_RIGHT);
        key(f.view, KeyEvent.KEYCODE_DPAD_RIGHT);
        assertEquals(180, f.view.getPeriodMinutes());
        key(f.view, KeyEvent.KEYCODE_DPAD_LEFT);
        assertEquals(120, f.view.getPeriodMinutes());
        assertEquals("left and right walked off the track", ClockView.HIT_PERIOD, f.view.getFocus());
        f.settle();
        f.draw();
        assertTrue("no ring around the track", sideRingInk(f, periodTrackY(PORTRAIT_W)) > 4);
        save(f.bitmap);

        // A key is a finished gesture, so unlike a drag it writes the pref without waiting.
        assertEquals(120, new ClockView(RuntimeEnvironment.getApplication()).getPeriodMinutes());
    }

    @Test
    @Config(qualifiers = "w411dp-h914dp-port-notnight-420dpi")
    public void theSizeTrackAnswersLeftAndRight() throws Exception {
        Fixture f = new Fixture(PORTRAIT_W, PORTRAIT_H);
        key(f.view, KeyEvent.KEYCODE_DPAD_DOWN);
        key(f.view, KeyEvent.KEYCODE_DPAD_DOWN);
        assertEquals(ClockView.HIT_SIZE, f.view.getFocus());
        key(f.view, KeyEvent.KEYCODE_DPAD_CENTER);
        assertTrue("the size panel never opened", f.view.isSizeOpen());
        assertEquals(ClockView.HIT_SLIDER, f.view.getFocus());

        key(f.view, KeyEvent.KEYCODE_DPAD_RIGHT);
        assertEquals(105, f.view.getTextScale());
        key(f.view, KeyEvent.KEYCODE_DPAD_RIGHT);
        key(f.view, KeyEvent.KEYCODE_DPAD_LEFT);
        assertEquals(105, f.view.getTextScale());
        key(f.view, KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals("centre moved a track that has no centre action", 105, f.view.getTextScale());
        assertEquals(ClockView.HIT_SLIDER, f.view.getFocus());
        f.settle();
        f.draw();
        assertReadoutDrawn(f);
        save(f.bitmap);
    }

    @Test
    @Config(qualifiers = "w411dp-h914dp-port-notnight-420dpi")
    public void backStepsOutBeforeQuitting() throws Exception {
        Fixture f = new Fixture(PORTRAIT_W, PORTRAIT_H);
        key(f.view, KeyEvent.KEYCODE_MENU);
        assertTrue("the menu key never opened the card", f.view.isMenuOpen());
        assertEquals(ClockView.HIT_STYLE_RING, f.view.getFocus());

        assertTrue("back was not taken", key(f.view, KeyEvent.KEYCODE_BACK));
        assertFalse(f.view.isMenuOpen());
        assertEquals(ClockView.HIT_MENU, f.view.getFocus());

        key(f.view, KeyEvent.KEYCODE_MENU);
        key(f.view, KeyEvent.KEYCODE_MENU);
        assertFalse("the menu key never closed the card", f.view.isMenuOpen());

        // With nothing open Back belongs to the activity, which is what quits the clock.
        assertFalse("back ate a quit", key(f.view, KeyEvent.KEYCODE_BACK));
    }

    /** A stale pointer must never fire something the screen is not showing. */
    @Test
    @Config(qualifiers = "w411dp-h914dp-port-notnight-420dpi")
    public void touchCannotLeaveThePointerSomewhereHidden() throws Exception {
        Fixture f = new Fixture(PORTRAIT_W, PORTRAIT_H);
        key(f.view, KeyEvent.KEYCODE_MENU);
        key(f.view, KeyEvent.KEYCODE_DPAD_DOWN);
        key(f.view, KeyEvent.KEYCODE_DPAD_DOWN);
        assertEquals(ClockView.HIT_PERIOD, f.view.getFocus());

        // A finger opens the size panel instead; the remote pointer is now inside a closed card.
        tap(f.view, sizeCentreX(PORTRAIT_W), headerCentreY(PORTRAIT_W));
        f.settle();
        assertTrue(f.view.isSizeOpen());
        int style = f.view.getStyle();
        key(f.view, KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals("centre fired a control the card no longer shows", style, f.view.getStyle());
        assertFalse(f.view.isMenuOpen());
        assertEquals(ClockView.HIT_MENU, f.view.getFocus());
    }

    @Test
    @Config(qualifiers = "w411dp-h914dp-port-notnight-420dpi")
    public void televisionSkipsTheLinksItCannotOpen() throws Exception {
        Fixture phone = new Fixture(PORTRAIT_W, PORTRAIT_H);
        walkToInfo(phone.view);
        key(phone.view, KeyEvent.KEYCODE_DPAD_CENTER);
        assertTrue(phone.view.isAboutOpen());
        assertEquals("a handset can open a browser", ClockView.HIT_CREDIT, phone.view.getFocus());
        key(phone.view, KeyEvent.KEYCODE_DPAD_DOWN);
        assertEquals(ClockView.HIT_FONT, phone.view.getFocus());

        Fixture tv = new Fixture(PORTRAIT_W, PORTRAIT_H);
        tv.becomeTelevision();
        assertTrue(tv.view.isTelevision());
        walkToInfo(tv.view);
        key(tv.view, KeyEvent.KEYCODE_DPAD_CENTER);
        assertTrue(tv.view.isAboutOpen());
        assertEquals("the pointer sits on a link nothing can open",
                ClockView.HIT_INFO, tv.view.getFocus());
        for (int i = 0; i < 6; i++) {
            key(tv.view, KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("a television focused a link",
                    tv.view.getFocus() != ClockView.HIT_CREDIT
                            && tv.view.getFocus() != ClockView.HIT_FONT);
        }
        key(tv.view, KeyEvent.KEYCODE_BACK);
        assertFalse(tv.view.isAboutOpen());
    }

    @Test
    @Config(qualifiers = "w731dp-h411dp-land-notnight-420dpi")
    public void televisionMovesContentPastTheOverscan() throws Exception {
        Fixture f = new Fixture(TV_W, TV_H);
        RectF before = f.view.contentBounds();
        f.draw();
        int overscanX = Math.round(TV_W * 0.03f);
        int overscanY = Math.max(Math.round(dp(20f)), Math.round(TV_H * 0.03f));

        f.becomeTelevision();
        RectF after = f.view.contentBounds();
        assertEquals("left inset", overscanX, Math.round(after.left - before.left), 2f);
        assertEquals("right inset", overscanX, Math.round(before.right - after.right), 2f);
        assertEquals("top inset", overscanY, Math.round(after.top - before.top), 2f);
        assertEquals("bottom inset", overscanY, Math.round(before.bottom - after.bottom), 2f);

        // The colour is not content: it still has to run under the clipped band.
        f.draw();
        assertColourReachesEveryEdge(f);
        save(f.bitmap);
    }

    /** The TV tile lives in the manifest, and a missing one silently hides the app from a TV. */
    @Test
    public void theManifestOffersATvTile() throws Exception {
        String manifest = new String(Files.readAllBytes(
                new File("src/main/AndroidManifest.xml").toPath()), StandardCharsets.UTF_8);
        assertTrue("no leanback launcher filter", manifest.contains("LEANBACK_LAUNCHER"));
        assertTrue("leanback is not declared", manifest.contains("android.software.leanback"));
        assertTrue("a touch screen is still required", manifest.contains("android.hardware.touchscreen")
                && manifest.contains("android:required=\"false\""));
        assertTrue("no banner for the TV home screen", manifest.contains("@drawable/tv_banner"));
        assertTrue("the banner was never drawn",
                new File("src/main/res/drawable/tv_banner.xml").isFile());

        // A banner the launcher cannot inflate is a tile that never appears, so paint it here.
        Drawable banner = RuntimeEnvironment.getApplication().getDrawable(R.drawable.tv_banner);
        banner.setBounds(0, 0, 320, 180);
        Bitmap tile = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888);
        banner.draw(new Canvas(tile));
        assertEquals("the tile has holes in it", 255, Color.alpha(tile.getPixel(2, 2)));
        assertEquals("the three discs never landed on the tile", Color.WHITE, tile.getPixel(33, 90));
    }

    // ---------------------------------------------------------------- plumbing

    private final class Fixture {
        final ClockView view;
        final Bitmap bitmap;
        final Canvas canvas;
        /** What the screen is painted right now, so ink can be told apart from the card. */
        int colour;

        Fixture(int width, int height) {
            this(width, height, ClockView.STYLE_HEX);
        }

        Fixture(int width, int height, int style) {
            view = new ClockView(RuntimeEnvironment.getApplication());
            view.setStyle(style);
            view.setSafeInsets(0, 0, 0, 0);
            view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            view.layout(0, 0, width, height);
            view.startTicking();
            settle();
            bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            canvas = new Canvas(bitmap);
        }

        /** Flips the view into a television uiMode the way a real config change would. */
        void becomeTelevision() {
            Configuration tv = new Configuration();
            tv.uiMode = Configuration.UI_MODE_TYPE_TELEVISION | Configuration.UI_MODE_NIGHT_NO;
            view.onEnvironmentChanged(tv);
            settle();
        }

        void draw() {
            view.draw(canvas);
        }

        int pixel(int x, int y) {
            return bitmap.getPixel(x, y);
        }

        void settle() {
            for (int i = 0; i < 40; i++) {
                shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS);
            }
            resync();
        }

        /** The colour the last tick settled on, whichever of the two sources is live. */
        void resync() {
            Calendar now = Calendar.getInstance();
            now.setTimeInMillis(System.currentTimeMillis());
            String hex = view.getStyle() == ClockView.STYLE_RING
                    ? ColourLoop.hexAt(now.getTimeInMillis(), view.getPeriodMinutes())
                    : ColourEngine.hex(now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE),
                            now.get(Calendar.SECOND), now.get(Calendar.MILLISECOND));
            colour = 0xFF000000 | Integer.parseInt(hex, 16);
        }
    }

    /** @return true when the press was consumed, which is how Back hands the quit over. */
    private static boolean key(View view, int keyCode) {
        long now = SystemClock.uptimeMillis();
        boolean down = view.dispatchKeyEvent(
                new KeyEvent(now, now + 1, KeyEvent.ACTION_DOWN, keyCode, 0));
        view.dispatchKeyEvent(new KeyEvent(now, now + 30, KeyEvent.ACTION_UP, keyCode, 0));
        return down;
    }

    private static void tap(View view, float x, float y) {
        long now = SystemClock.uptimeMillis();
        view.dispatchTouchEvent(MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0));
        view.dispatchTouchEvent(MotionEvent.obtain(now, now + 10, MotionEvent.ACTION_UP, x, y, 0));
    }

    private static void walkToInfo(ClockView view) {
        key(view, KeyEvent.KEYCODE_DPAD_DOWN);
        key(view, KeyEvent.KEYCODE_DPAD_DOWN);
        key(view, KeyEvent.KEYCODE_DPAD_DOWN);
        assertEquals(ClockView.HIT_INFO, view.getFocus());
    }

    // ---------------------------------------------------------------- geometry
    // These mirror ClockView.layout() and layoutMenu(), the same way the render tests do.

    /** The content pad is 1.89% of the width, clamped to 10..22dp. */
    private static float outerPad(int width) {
        return Math.min(dp(22f), Math.max(dp(10f), width * 0.0189f));
    }

    private static float headerPad(int width) {
        return width > dp(800) ? dp(28f) : dp(20f);
    }

    private static float headerCentreY(int width) {
        return outerPad(width) + headerPad(width) + dp(40f) / 2f;
    }

    private static float infoCentreX(int width) {
        return width - outerPad(width) - headerPad(width) - dp(40f) / 2f;
    }

    private static float sizeCentreX(int width) {
        return infoCentreX(width) - dp(12f) - dp(40f);
    }

    private static float menuCentreX(int width) {
        return sizeCentreX(width) - dp(12f) - dp(40f);
    }

    private static float menuCardRight(int width) {
        return width - outerPad(width) - headerPad(width);
    }

    private static float menuCardLeft(int width) {
        float room = width - 2f * outerPad(width) - 2f * headerPad(width);
        return menuCardRight(width) - Math.min(dp(300f), room);
    }

    private static float menuCardTop(int width) {
        return outerPad(width) + headerPad(width) + dp(40f) + dp(12f);
    }

    private static float ringRowCentreY(int width) {
        return menuCardTop(width) + dp(18f) + dp(10f) + dp(11f) + dp(44f) / 2f;
    }

    private static float hexRowCentreY(int width) {
        return ringRowCentreY(width) + dp(44f);
    }

    private static float periodTrackY(int width) {
        return hexRowCentreY(width) + dp(22f) + dp(8f) + dp(12f) + dp(26f);
    }

    /**
     * Ink crossing the top of a disc. The ring runs dp(25) out from its centre, the disc itself
     * stops at dp(20), and its neighbours are dp(52) away, so nothing else can reach there.
     */
    private static int topRingInk(Fixture f, float cx, float cy) {
        int found = 0;
        for (int y = Math.round(cy - dp(27f)); y <= Math.round(cy - dp(22f)); y++) {
            for (int x = Math.round(cx - dp(6f)); x <= Math.round(cx + dp(6f)); x++) {
                if (!close(f.pixel(x, y), f.colour, SHADE)) {
                    found++;
                }
            }
        }
        return found;
    }

    /**
     * Ink crossing the left edge of a card row. The ring is dp(6) inside the card and its copy
     * starts dp(18) inside, so a strip at dp(3..10) holds the ring or nothing.
     */
    private static int sideRingInk(Fixture f, float rowCentreY) {
        int left = Math.round(menuCardLeft(f.view.getWidth()) + dp(3f));
        int right = Math.round(menuCardLeft(f.view.getWidth()) + dp(10f));
        int found = 0;
        for (int y = Math.round(rowCentreY - dp(8f)); y <= Math.round(rowCentreY + dp(8f)); y++) {
            for (int x = left; x <= right; x++) {
                int pixel = f.pixel(x, y);
                if (!close(pixel, f.colour, SHADE) && !close(pixel, PAGE, 8)) {
                    found++;
                }
            }
        }
        return found;
    }

    /** The big digits are the one thing the clock always owes the user, keys or no keys. */
    private static void assertReadoutDrawn(Fixture f) {
        int width = f.view.getWidth();
        int height = f.view.getHeight();
        int from = Math.round(outerPad(width));
        int right = Math.round(width - outerPad(width));
        int found = 0;
        for (int y = Math.round(height * 0.3f); y < Math.round(height * 0.55f); y += 2) {
            for (int x = from; x < right; x += 2) {
                if (!close(f.pixel(x, y), f.colour, SHADE)) {
                    found++;
                }
            }
        }
        assertTrue("the readout vanished: " + found, found > 200);
    }

    private static void assertColourReachesEveryEdge(Fixture f) {
        int width = f.view.getWidth();
        int height = f.view.getHeight();
        int[][] points = {{4, 4}, {width - 5, 4}, {4, height - 5}, {width - 5, height - 5},
                {width / 2, 4}, {width / 2, height - 5}, {4, height / 2}, {width - 5, height / 2}};
        for (int[] point : points) {
            assertTrue("(" + point[0] + "," + point[1] + ") is not the clock colour",
                    close(f.pixel(point[0], point[1]), f.colour, SHADE));
        }
    }

    private static boolean close(int pixel, int colour, int tolerance) {
        return Math.abs(Color.red(pixel) - Color.red(colour)) <= tolerance
                && Math.abs(Color.green(pixel) - Color.green(colour)) <= tolerance
                && Math.abs(Color.blue(pixel) - Color.blue(colour)) <= tolerance;
    }

    private static float dp(float value) {
        return value * DENSITY;
    }

    private void save(Bitmap bitmap) throws Exception {
        File dir = new File("build/render-check");
        dir.mkdirs();
        File file = new File(dir, name.getMethodName() + ".png");
        FileOutputStream out = new FileOutputStream(file);
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        out.close();
    }
}
