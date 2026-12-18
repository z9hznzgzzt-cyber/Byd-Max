package com.bydmax.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Diálogos de PIN, configuração de limites e tela ativa minimalista do Modo Valet. */
final class ValetUi {
    private static final int SPEED_STEP_KMH = 5;

    static final class ActiveTheme {
        final boolean light;
        final int background;
        final int titleColor;
        final int detailsColor;
        final int noticeColor;
        final int buttonBackground;
        final int buttonText;

        ActiveTheme(boolean light, int background, int titleColor, int detailsColor,
                    int noticeColor, int buttonBackground, int buttonText) {
            this.light = light;
            this.background = background;
            this.titleColor = titleColor;
            this.detailsColor = detailsColor;
            this.noticeColor = noticeColor;
            this.buttonBackground = buttonBackground;
            this.buttonText = buttonText;
        }
    }

    static ActiveTheme resolveActiveTheme(ThemeManager.Palette palette) {
        boolean light = palette != null && palette.light;
        if (light) {
            return new ActiveTheme(
                    true,
                    Color.WHITE,
                    0xFF111111,
                    0xFF333333,
                    0xFF5A6570,
                    0xFF111111,
                    Color.WHITE);
        }
        return new ActiveTheme(
                false,
                Color.BLACK,
                Color.WHITE,
                0xFFD4DCE4,
                0xFF9AA5B1,
                Color.WHITE,
                Color.BLACK);
    }

    /** Tela ativa minimalista exibida em tela cheia enquanto o Modo Valet está ativo. */
    static final class ActiveScreen {
        final LinearLayout root;
        final TextView speedAlertBanner;
        final TextView title;
        final TextView limits;
        final TextView launcherNotice;
        final Button exitButton;
        private ActiveTheme currentTheme;

        ActiveScreen(Context context, Runnable onExitClick) {
            root = new LinearLayout(context);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setGravity(Gravity.CENTER_HORIZONTAL);
            root.setClickable(true);
            root.setFocusable(true);
            root.setVisibility(View.GONE);
            int pad = ThemeViews.dp(root, 32);
            root.setPadding(pad, pad, pad, pad);

            speedAlertBanner = new TextView(context);
            speedAlertBanner.setTextSize(22);
            speedAlertBanner.setTypeface(Typeface.DEFAULT_BOLD);
            speedAlertBanner.setGravity(Gravity.CENTER);
            speedAlertBanner.setTextColor(Color.WHITE);
            int bannerPadH = ThemeViews.dp(root, 20);
            int bannerPadV = ThemeViews.dp(root, 14);
            speedAlertBanner.setPadding(bannerPadH, bannerPadV, bannerPadH, bannerPadV);
            speedAlertBanner.setVisibility(View.GONE);
            LinearLayout.LayoutParams alertLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            alertLp.bottomMargin = ThemeViews.dp(root, 16);
            root.addView(speedAlertBanner, alertLp);

            LinearLayout center = new LinearLayout(context);
            center.setOrientation(LinearLayout.VERTICAL);
            center.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams centerLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
            root.addView(center, centerLp);

            title = new TextView(context);
            title.setText("Modo Valet");
            title.setTextSize(42);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            title.setGravity(Gravity.CENTER);
            center.addView(title, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            limits = new TextView(context);
            limits.setTextSize(18);
            limits.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams limitsLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            limitsLp.topMargin = ThemeViews.dp(root, 18);
            center.addView(limits, limitsLp);

            launcherNotice = new TextView(context);
            launcherNotice.setText("Para funcionamento ideal e proteção contínua, configure o BYD Max como launcher principal da central.");
            launcherNotice.setTextSize(14);
            launcherNotice.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams noticeLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            noticeLp.topMargin = ThemeViews.dp(root, 20);
            center.addView(launcherNotice, noticeLp);

            exitButton = new Button(context);
            exitButton.setText("Sair do Modo Valet");
            exitButton.setAllCaps(false);
            exitButton.setTextSize(18);
            exitButton.setTypeface(Typeface.DEFAULT_BOLD);
            exitButton.setMinHeight(ThemeViews.dp(root, 64));
            exitButton.setOnClickListener(v -> {
                if (onExitClick != null) onExitClick.run();
            });
            LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            btnLp.topMargin = ThemeViews.dp(root, 16);
            root.addView(exitButton, btnLp);
        }

        void bind(ValetManager valet) {
            int radiusKm = valet.getSafeZoneRadiusKm();
            int speedLimitKmh = valet.getSpeedLimitKmh();
            limits.setText(String.format(Locale.ROOT,
                    "Raio da zona segura: %d km\nVelocidade máxima permitida: %s",
                    radiusKm, ValetManager.speedLimitLabel(speedLimitKmh)));
            int count = LocalAutomationEngine.shared(limits.getContext()).store().valetCount();
            limits.append("\n" + valetCountLabel(count));
        }

        void updateSpeed(Double speedKmh, int speedLimitKmh) {
            int clampedLimit = ValetManager.clampSpeedLimitKmh(speedLimitKmh);
            if (speedKmh != null && Double.isFinite(speedKmh) && speedKmh > clampedLimit) {
                speedAlertBanner.setText(String.format(Locale.ROOT,
                        "EXCESSO DE VELOCIDADE · %.0f km/h (limite: %d km/h)",
                        speedKmh, clampedLimit));
                speedAlertBanner.setVisibility(View.VISIBLE);
            } else {
                speedAlertBanner.setVisibility(View.GONE);
            }
        }

        boolean isSpeedAlertVisible() {
            return speedAlertBanner.getVisibility() == View.VISIBLE;
        }

        void applyTheme(ThemeManager.Palette palette) {
            ActiveTheme t = resolveActiveTheme(palette);
            currentTheme = t;
            root.setBackgroundColor(t.background);
            title.setTextColor(t.titleColor);
            limits.setTextColor(t.detailsColor);
            launcherNotice.setTextColor(t.noticeColor);

            GradientDrawable alertBg = new GradientDrawable();
            alertBg.setColor(0xFFD32F2F);
            alertBg.setCornerRadius(ThemeViews.dp(root, 14));
            speedAlertBanner.setBackground(alertBg);
            speedAlertBanner.setTextColor(Color.WHITE);

            GradientDrawable bg = new GradientDrawable();
            bg.setColor(t.buttonBackground);
            bg.setCornerRadius(ThemeViews.dp(root, 16));
            exitButton.setBackground(bg);
            exitButton.setTextColor(t.buttonText);
        }

        ActiveTheme theme() {
            return currentTheme;
        }
    }

    private ValetUi() {}

    static void requireUnlock(Activity activity, ValetManager valet, Runnable onUnlocked) {
        requireUnlock(activity, valet, onUnlocked, null);
    }

    static void requireUnlock(Activity activity, ValetManager valet, Runnable onUnlocked, Runnable onCancel) {
        if (!valet.isActive()) {
            onUnlocked.run();
            return;
        }
        EditText pinInput = pinField(activity, "PIN Valet (4–6 dígitos)");
        new AlertDialog.Builder(activity)
                .setTitle("Modo Valet ativo")
                .setMessage("Informe o PIN para liberar este recurso.")
                .setView(pinInput)
                .setPositiveButton("Desbloquear", (d, w) -> {
                    String pin = pinInput.getText().toString().trim();
                    if (valet.verifyPin(pin)) {
                        onUnlocked.run();
                    } else {
                        Toast.makeText(activity, "PIN incorreto", Toast.LENGTH_SHORT).show();
                        if (onCancel != null) onCancel.run();
                    }
                })
                .setNegativeButton("Cancelar", (d, w) -> {
                    if (onCancel != null) onCancel.run();
                })
                .setOnCancelListener(d -> {
                    if (onCancel != null) onCancel.run();
                })
                .show();
    }

    static String valetCountLabel(int count) {
        if (count == 0) return "Nenhuma automação autorizada no modo valet";
        if (count == 1) return "1 automação autorizada no modo valet";
        return count + " automações autorizadas no modo valet";
    }

    static void promptDeactivate(MainActivity activity, ValetManager valet, Runnable onChanged) {
        EditText pinInput = pinField(activity, "PIN Valet (4–6 dígitos)");
        new AlertDialog.Builder(activity)
                .setTitle("Desativar Modo Valet")
                .setMessage("Informe o PIN para encerrar a sessão Valet e ver o resumo.")
                .setView(pinInput)
                .setPositiveButton("Desativar", (d, w) -> {
                    String pin = pinInput.getText().toString().trim();
                    ValetManager.SessionSummary summary = valet.deactivate(
                            pin, System.currentTimeMillis(), activity.currentOdometerKm());
                    if (summary == null) {
                        Toast.makeText(activity, "PIN incorreto", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    AutomationMonitorService.sync(activity);
                    if (onChanged != null) onChanged.run();
                    new AlertDialog.Builder(activity)
                            .setTitle("Resumo da sessão Valet")
                            .setMessage(summary.format())
                            .setPositiveButton("OK", null)
                            .show();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    static void render(MainActivity activity, LinearLayout parent, ThemeManager.Palette palette) {
        ValetManager valet = ValetManager.shared(activity);
        boolean active = valet.isActive();

        TextView status = new TextView(activity);
        status.setText(active ? "Modo Valet ativo" : "Modo Valet inativo");
        status.setTextSize(18);
        status.setTypeface(Typeface.DEFAULT_BOLD);
        status.setTextColor(active ? palette.accent : palette.text);
        status.setPadding(ThemeViews.dp(parent, 6), ThemeViews.dp(parent, 8),
                ThemeViews.dp(parent, 6), ThemeViews.dp(parent, 8));
        parent.addView(status);

        TextView note = new TextView(activity);
        note.setText("Quando ativo, exibe tela minimalista dedicada, bloqueia Engenharia/Sonda, Configurações/ADB local, Automações e Controles de Carroceria/Energia com PIN local (SHA-256 + salt) e registra velocidade máxima, excedentes, odômetro e saída de zona segura.");
        note.setTextSize(13);
        note.setTextColor(palette.muted);
        note.setPadding(ThemeViews.dp(parent, 6), 0, ThemeViews.dp(parent, 6), ThemeViews.dp(parent, 12));
        parent.addView(note);

        renderSafeZoneRadiusSection(activity, parent, valet, palette, !active);
        renderSpeedLimitSection(activity, parent, valet, palette, !active);

        if (active) {
            addButton(parent, "Desativar Modo Valet (exige PIN)", palette,
                    () -> promptDeactivate(activity, valet, () -> {
                        activity.refreshValetBanner();
                        activity.refreshSection();
                    }));
        } else {
            addButton(parent, valet.hasPin() ? "Alterar PIN Valet" : "Definir PIN Valet (4–6 dígitos)", palette,
                    () -> configurePinDialog(activity, valet));
            addButton(parent, "Ativar Modo Valet", palette, () -> tryActivate(activity, valet));
        }

        addButton(parent, "Histórico de sessões Valet", palette, () -> showSessionsDialog(activity, valet));
    }

    static boolean tryActivate(MainActivity activity, ValetManager valet) {
        if (!valet.hasPin()) {
            Toast.makeText(activity, "Defina um PIN antes de ativar o Modo Valet", Toast.LENGTH_LONG).show();
            configurePinDialog(activity, valet);
            return false;
        }
        ValetManager.LocationPrerequisite prereq = ValetManager.checkLocationPrerequisite(activity);
        if (prereq == ValetManager.LocationPrerequisite.MISSING_PERMISSION) {
            new AlertDialog.Builder(activity)
                    .setTitle("Permissão de localização necessária")
                    .setMessage("O Modo Valet precisa de permissão de localização precisa (GPS) para ancorar e monitorar a Safe Zone continuamente.")
                    .setPositiveButton("Permitir localização", (d, w) -> activity.requestValetLocationPermission())
                    .setNegativeButton("Cancelar", null)
                    .show();
            return false;
        }
        if (prereq == ValetManager.LocationPrerequisite.GPS_DISABLED) {
            new AlertDialog.Builder(activity)
                    .setTitle("GPS/Localização desativado")
                    .setMessage("Ative o GPS/localização do sistema antes de iniciar o Modo Valet para monitorar a Safe Zone.")
                    .setPositiveButton("Abrir localização", (d, w) ->
                            SystemSettingsNavigator.open(activity, "Localização",
                                    Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                    .setNegativeButton("Cancelar", null)
                    .show();
            return false;
        }
        Location lastKnown = activity.lastKnownLocation();
        valet.activateWithLocation(System.currentTimeMillis(), activity.currentOdometerKm(), lastKnown);
        AutomationMonitorService.sync(activity);
        activity.refreshValetBanner();
        activity.refreshSection();
        String msg = valet.hasAnchor()
                ? "Modo Valet ativo"
                : "Modo Valet ativo · aguardando fix GPS ≤ 50 m para ancorar Safe Zone";
        Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show();
        return true;
    }

    private static void renderSafeZoneRadiusSection(
            Activity activity, LinearLayout parent, ValetManager valet,
            ThemeManager.Palette palette, boolean enabled) {
        int currentRadius = valet.getSafeZoneRadiusKm();
        int padH = ThemeViews.dp(parent, 6);

        TextView label = new TextView(activity);
        label.setTextSize(15);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setTextColor(palette.text);
        label.setPadding(padH, ThemeViews.dp(parent, 8), padH, ThemeViews.dp(parent, 2));
        parent.addView(label);

        TextView alertView = new TextView(activity);
        alertView.setTextSize(13);
        alertView.setPadding(padH, 0, padH, ThemeViews.dp(parent, 6));
        parent.addView(alertView);

        SeekBar slider = new SeekBar(activity);
        slider.setMax(ValetManager.MAX_SAFE_RADIUS_KM - ValetManager.MIN_SAFE_RADIUS_KM);
        slider.setProgress(currentRadius - ValetManager.MIN_SAFE_RADIUS_KM);
        slider.setEnabled(enabled);
        LinearLayout.LayoutParams sliderLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sliderLp.setMargins(0, 0, 0, ThemeViews.dp(parent, 10));
        parent.addView(slider, sliderLp);

        updateRadiusLabels(label, alertView, currentRadius, palette);

        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int km = ValetManager.MIN_SAFE_RADIUS_KM + progress;
                valet.setSafeZoneRadiusKm(km);
                updateRadiusLabels(label, alertView, km, palette);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
    }

    private static void updateRadiusLabels(
            TextView label, TextView alertView, int radiusKm, ThemeManager.Palette palette) {
        label.setText(String.format(Locale.ROOT, "Raio da Safe Zone: %d km", radiusKm));
        ValetManager.RadiusAlert alert = ValetManager.radiusAlert(radiusKm);
        alertView.setText(ValetManager.radiusAlertMessage(radiusKm));
        alertView.setTextColor(alert == ValetManager.RadiusAlert.BALANCED ? palette.muted : palette.demo);
    }

    private static void renderSpeedLimitSection(
            Activity activity, LinearLayout parent, ValetManager valet,
            ThemeManager.Palette palette, boolean enabled) {
        int currentLimit = valet.getSpeedLimitKmh();
        int padH = ThemeViews.dp(parent, 6);

        TextView label = new TextView(activity);
        label.setTextSize(15);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setTextColor(palette.text);
        label.setPadding(padH, ThemeViews.dp(parent, 8), padH, ThemeViews.dp(parent, 2));
        parent.addView(label);

        TextView hint = new TextView(activity);
        hint.setTextSize(13);
        hint.setPadding(padH, 0, padH, ThemeViews.dp(parent, 6));
        parent.addView(hint);

        int steps = (ValetManager.MAX_SPEED_LIMIT_KMH - ValetManager.MIN_SPEED_LIMIT_KMH) / SPEED_STEP_KMH;
        SeekBar slider = new SeekBar(activity);
        slider.setMax(steps);
        slider.setProgress((currentLimit - ValetManager.MIN_SPEED_LIMIT_KMH) / SPEED_STEP_KMH);
        slider.setEnabled(enabled);
        LinearLayout.LayoutParams sliderLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sliderLp.setMargins(0, 0, 0, ThemeViews.dp(parent, 12));
        parent.addView(slider, sliderLp);

        updateSpeedLabels(label, hint, currentLimit, palette);

        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int kmh = ValetManager.MIN_SPEED_LIMIT_KMH + (progress * SPEED_STEP_KMH);
                valet.setSpeedLimitKmh(kmh);
                updateSpeedLabels(label, hint, kmh, palette);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
    }

    private static void updateSpeedLabels(
            TextView label, TextView hint, int speedLimitKmh, ThemeManager.Palette palette) {
        label.setText(String.format(Locale.ROOT, "Limite de velocidade: %s",
                ValetManager.speedLimitLabel(speedLimitKmh)));
        if (ValetManager.isRecommendedSpeedLimit(speedLimitKmh)) {
            hint.setText("60 km/h é o valor recomendado para manobras e deslocamentos urbanos.");
            hint.setTextColor(palette.accent);
        } else {
            hint.setText("Valor recomendado: 60 km/h. Picos e excedentes acima do limite são registrados na sessão.");
            hint.setTextColor(palette.muted);
        }
    }

    private static void configurePinDialog(MainActivity activity, ValetManager valet) {
        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        int pad = ThemeViews.dp(form, 16);
        form.setPadding(pad, pad, pad, pad);

        EditText current = valet.hasPin() ? pinField(activity, "PIN atual") : null;
        EditText next = pinField(activity, "Novo PIN (4–6 dígitos)");
        EditText confirm = pinField(activity, "Confirmar novo PIN");
        if (current != null) form.addView(current);
        form.addView(next);
        form.addView(confirm);

        new AlertDialog.Builder(activity)
                .setTitle(valet.hasPin() ? "Alterar PIN Valet" : "Definir PIN Valet")
                .setView(form)
                .setPositiveButton("Salvar", (d, w) -> {
                    if (current != null && !valet.verifyPin(current.getText().toString().trim())) {
                        Toast.makeText(activity, "PIN atual incorreto", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    String p1 = next.getText().toString().trim();
                    String p2 = confirm.getText().toString().trim();
                    if (!ValetManager.validPin(p1)) {
                        Toast.makeText(activity, "O PIN deve ter de 4 a 6 dígitos numéricos", Toast.LENGTH_LONG).show();
                        return;
                    }
                    if (!p1.equals(p2)) {
                        Toast.makeText(activity, "Os PINs não coincidem", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    valet.setPin(p1);
                    Toast.makeText(activity, "PIN salvo", Toast.LENGTH_SHORT).show();
                    activity.refreshSection();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private static void showSessionsDialog(MainActivity activity, ValetManager valet) {
        List<ValetManager.SessionSummary> sessions = valet.listSessions(20);
        StringBuilder sb = new StringBuilder();
        SimpleDateFormat fmt = new SimpleDateFormat("dd/MM HH:mm", Locale.ROOT);
        if (sessions.isEmpty()) {
            sb.append("Nenhuma sessão Valet registrada.");
        } else {
            for (ValetManager.SessionSummary s : sessions) {
                sb.append(fmt.format(new Date(s.startedAt))).append("\n")
                        .append(s.format()).append("\n\n");
            }
        }
        new AlertDialog.Builder(activity)
                .setTitle("Sessões Valet")
                .setMessage(sb.toString().trim())
                .setPositiveButton("Fechar", null)
                .show();
    }

    private static EditText pinField(Activity activity, String hint) {
        EditText e = new EditText(activity);
        e.setHint(hint);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)});
        return e;
    }

    private static void addButton(LinearLayout parent, String label, ThemeManager.Palette p, Runnable action) {
        Button b = new Button(parent.getContext());
        b.setText(label);
        b.setAllCaps(false);
        b.setMinHeight(ThemeViews.dp(parent, 48));
        b.setOnClickListener(v -> action.run());
        ThemeViews.button(b, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, ThemeViews.dp(parent, 4), 0, ThemeViews.dp(parent, 4));
        parent.addView(b, lp);
    }
}
