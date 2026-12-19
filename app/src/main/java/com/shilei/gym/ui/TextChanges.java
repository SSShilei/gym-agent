package com.shilei.gym.ui;

import android.text.Editable;
import android.text.TextWatcher;
import android.widget.TextView;
import java.util.function.Consumer;

public final class TextChanges {
    private TextChanges() {}

    public static void after(TextView input, Consumer<Editable> update) {
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable value) { update.accept(value); }
        });
    }
}
