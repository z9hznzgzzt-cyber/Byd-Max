package com.bydmax.app;

import android.app.AlertDialog;
import android.content.Context;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.function.Consumer;

final class HomeAssistantDialog {
    private HomeAssistantDialog() {}

    static void show(Context context, Consumer<HomeAssistantTelemetry.Request> submit) {
        ScrollView scroll = new ScrollView(context);
        LinearLayout fields = new LinearLayout(context);
        int padding = Math.round(20 * context.getResources().getDisplayMetrics().density);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(padding, 0, padding, padding);
        scroll.addView(fields);

        TextView introduction = new TextView(context);
        introduction.setText("Use os IDs dos sensores do seu carro. Para o primeiro teste, basta a bateria.");
        fields.addView(introduction);
        EditText address = input(fields, "Endereço HTTPS", InputType.TYPE_TEXT_VARIATION_URI);
        EditText token = input(fields, "Token de acesso", InputType.TYPE_TEXT_VARIATION_PASSWORD);
        token.setSaveEnabled(false);
        EditText battery = input(fields, "Sensor de bateria (%)", InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        EditText fuel = input(fields, "Sensor de combustível (%) · opcional", InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        EditText range = input(fields, "Sensor de autonomia elétrica · opcional", InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        TextView error = new TextView(context);
        error.setAccessibilityLiveRegion(TextView.ACCESSIBILITY_LIVE_REGION_POLITE);
        fields.addView(error);

        AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle("Telemetria via Home Assistant")
                .setView(scroll)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Consultar", null)
                .create();
        dialog.setOnDismissListener(ignored -> token.setText(""));
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                HomeAssistantTelemetry.Request request = new HomeAssistantTelemetry.Request(
                        address.getText().toString(), token.getText().toString(),
                        battery.getText().toString(), fuel.getText().toString(), range.getText().toString());
                dialog.dismiss();
                submit.accept(request);
            } catch (IllegalArgumentException invalid) {
                error.setText(invalid.getMessage());
            }
        });
    }

    private static EditText input(LinearLayout parent, String hint, int variation) {
        EditText value = new EditText(parent.getContext());
        value.setSingleLine(true);
        value.setInputType(InputType.TYPE_CLASS_TEXT | variation);
        value.setHint(hint);
        parent.addView(value);
        return value;
    }
}
