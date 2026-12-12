package com.bydmax.app;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import androidx.test.core.app.ApplicationProvider;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class DockLayoutTest {
    @Test @Config(qualifiers="w360dp-h800dp-port")
    public void portrait() { check(360, LinearLayout.VERTICAL); }

    @Test @Config(qualifiers="w960dp-h540dp-land")
    public void landscape() { check(960, LinearLayout.HORIZONTAL); }

    private void check(int width, int orientation) {
        Context app = ApplicationProvider.getApplicationContext();
        ThemeManager theme = new ThemeManager(app);
        for (ThemeManager.DockSize size : ThemeManager.DockSize.values()) {
            theme.set(size);
            LinearLayout bar = (LinearLayout)LayoutInflater.from(app).inflate(R.layout.global_dock,null);
            DockOverlayService.styleBar(bar, theme, app.getResources().getConfiguration());
            int pixels = ThemeViews.dp(bar,width);
            bar.measure(View.MeasureSpec.makeMeasureSpec(pixels, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            bar.layout(0,0,pixels,bar.getMeasuredHeight());
            assertEquals(orientation, bar.getOrientation());
            View close = bar.findViewById(R.id.global_close);
            assertTrue(close.getWidth() >= ThemeViews.dp(bar,48));
            assertTrue(close.getHeight() >= ThemeViews.dp(bar,48));
            assertTrue(close.getRight() <= ((View)close.getParent()).getWidth());
            assertEquals(View.VISIBLE,close.getVisibility());
            assertTrue(bar.findViewById(R.id.global_play).getWidth() >= ThemeViews.dp(bar,48));
            assertFalse(bar.findViewById(R.id.global_climate).isClickable());
            assertEquals(size == ThemeManager.DockSize.COMPACT ? View.GONE : View.VISIBLE,
                    bar.findViewById(R.id.global_shortcut).getVisibility());
        }
    }
}
