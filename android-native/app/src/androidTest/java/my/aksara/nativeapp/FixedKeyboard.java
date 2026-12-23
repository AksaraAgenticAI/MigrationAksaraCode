package my.aksara.nativeapp;

import android.graphics.Color;
import android.inputmethodservice.InputMethodService;
import android.view.View;
import android.widget.FrameLayout;

/** A real input method that only takes up space. Java, because the test APK's own process has no Kotlin library. */
public final class FixedKeyboard extends InputMethodService {
    @Override public View onCreateInputView() {
        FrameLayout keyboard = new FrameLayout(this);
        View keys = new View(this);
        keys.setBackgroundColor(Color.DKGRAY);
        keyboard.addView(keys, FrameLayout.LayoutParams.MATCH_PARENT, Math.round(220 * getResources().getDisplayMetrics().density));
        return keyboard;
    }
    @Override public boolean onEvaluateFullscreenMode() { return false; }
    @Override public boolean onEvaluateInputViewShown() { return true; }
}
