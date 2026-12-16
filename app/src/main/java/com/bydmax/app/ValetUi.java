package com.bydmax.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputFilter;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Diálogos de PIN e tela do Modo Valet. */
final class ValetUi {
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
        status.setTextColor(active ? palette.accent : palette.text);
        status.setPadding(ThemeViews.dp(parent, 6), ThemeViews.dp(parent, 8),
                ThemeViews.dp(parent, 6), ThemeViews.dp(parent, 8));
        parent.addView(status);

        TextView note = new TextView(activity);
        note.setText("Quando ativo, bloqueia Engenharia/Sonda, Configurações/ADB local, Automações e Controles de Carroceria/Energia com PIN local (SHA-256 + salt) e registra velocidade máxima, odômetro e saída de zona segura.");
        note.setTextSize(13);
        note.setTextColor(palette.muted);
        note.setPadding(ThemeViews.dp(parent, 6), 0, ThemeViews.dp(parent, 6), ThemeViews.dp(parent, 12));
        parent.addView(note);

        if (active) {
            addButton(parent, "Desativar Modo Valet (exige PIN)", palette,
                    () -> promptDeactivate(activity, valet, () -> {
                        activity.refreshValetBanner();
                        activity.refreshSection();
                    }));
        } else {
            addButton(parent, valet.hasPin() ? "Alterar PIN Valet" : "Definir PIN Valet (4–6 dígitos)", palette,
                    () -> configurePinDialog(activity, valet));
            addButton(parent, "Ativar Modo Valet", palette, () -> {
                if (!valet.hasPin()) {
                    Toast.makeText(activity, "Defina um PIN antes de ativar o Modo Valet", Toast.LENGTH_LONG).show();
                    configurePinDialog(activity, valet);
                    return;
                }
                valet.activate(System.currentTimeMillis(), activity.currentOdometerKm());
                activity.refreshValetBanner();
                activity.refreshSection();
                Toast.makeText(activity, "Modo Valet ativo", Toast.LENGTH_SHORT).show();
            });
        }

        addButton(parent, "Histórico de sessões Valet", palette, () -> showSessionsDialog(activity, valet));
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
