package org.schabi.newpipe.util;

import android.content.Context;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.livefront.bridge.Bridge;
import com.livefront.bridge.SavedStateHandler;

import org.schabi.newpipe.aksara.SavedFields;

/**
 * Configures Bridge's state saver.
 */
public final class BridgeStateSaverInitializer {

    public static void init(final Context context) {
        Bridge.initialize(context, new SavedStateHandler() {
            @Override
            public void saveInstanceState(
                @NonNull final Object target,
                @NonNull final Bundle state) {
                SavedFields.save(target, state);
            }

            @Override
            public void restoreInstanceState(
                @NonNull final Object target,
                @Nullable final Bundle state) {
                SavedFields.restore(target, state);
            }
        });
    }

    private BridgeStateSaverInitializer() {
    }
}
