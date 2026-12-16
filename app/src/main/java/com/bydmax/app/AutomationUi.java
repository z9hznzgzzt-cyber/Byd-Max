package com.bydmax.app;

import android.app.AlertDialog;
import android.location.Location;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Interface enxuta de gestão de safe_zones, regras de automação e automation_log. */
final class AutomationUi {
    private AutomationUi() {}

    static void render(MainActivity activity, LinearLayout parent, ThemeManager.Palette palette) {
        LocalAutomationEngine engine = LocalAutomationEngine.shared(activity);
        AutomationStore store = engine.store();

        Switch master = new Switch(activity);
        master.setText("Automação local ativa (mestre)");
        master.setMinHeight(ThemeViews.dp(parent, 52));
        master.setChecked(store.isMasterEnabled());
        master.setTextColor(palette.text);
        master.setOnClickListener(v -> {
            store.setMasterEnabled(master.isChecked());
            Toast.makeText(activity, master.isChecked()
                    ? "Automação ativada (sujeita ao SafetyGate)"
                    : "Automação desativada", Toast.LENGTH_SHORT).show();
        });
        parent.addView(master);

        addNote(parent, "100% offline. Ações físicas exigem modo Real, P e 0 km/h (telemetria ≤ 1 s). Regras novas começam em dry-run com cooldown mínimo de 60 s.", palette);

        addSectionHeader(parent, "Zonas seguras (safe_zones)", palette);
        addButton(parent, "+ Nova zona segura", palette, () -> editZoneDialog(activity, store, null));
        List<AutomationStore.SafeZone> zones = store.listZones();
        if (zones.isEmpty()) {
            addNote(parent, "Nenhuma zona cadastrada.", palette);
        } else {
            for (AutomationStore.SafeZone z : zones) {
                String label = String.format(Locale.ROOT, "%s · %.5f, %.5f · %.0f m · %s",
                        z.name, z.lat, z.lng, z.radiusM, z.enabled ? "Ativa" : "Pausada");
                addButton(parent, label, palette, () -> editZoneDialog(activity, store, z));
            }
        }

        addSectionHeader(parent, "Regras de automação", palette);
        addButton(parent, "+ Nova regra", palette, () -> editRuleDialog(activity, store, zones, null));
        List<AutomationStore.AutomationRule> rules = store.listRules();
        if (rules.isEmpty()) {
            addNote(parent, "Nenhuma regra cadastrada.", palette);
        } else {
            for (AutomationStore.AutomationRule r : rules) {
                LocalAutomationEngine.TriggerType tt = LocalAutomationEngine.TriggerType.parse(r.triggerType);
                LocalAutomationEngine.ActionType at = LocalAutomationEngine.ActionType.parse(r.actionType);
                String desc = r.name + " · " + (tt == null ? r.triggerType : tt.label)
                        + " → " + (at == null ? r.actionType : at.describe(r.actionValue))
                        + (r.dryRun ? " · DRY-RUN" : " · REAL")
                        + (r.enabled ? " · ON" : " · OFF");
                addButton(parent, desc, palette, () -> editRuleDialog(activity, store, zones, r));
            }
        }

        addSectionHeader(parent, "Histórico (automation_log)", palette);
        addButton(parent, "Visualizar histórico recente", palette, () -> showLogDialog(activity, store));
    }

    private static void editZoneDialog(MainActivity activity, AutomationStore store, AutomationStore.SafeZone existing) {
        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        int pad = ThemeViews.dp(form, 16);
        form.setPadding(pad, pad, pad, pad);

        EditText name = input(activity, "Nome (ex.: Garagem)", existing == null ? "" : existing.name, InputType.TYPE_CLASS_TEXT);
        EditText lat = input(activity, "Latitude", existing == null ? "" : String.valueOf(existing.lat),
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        EditText lng = input(activity, "Longitude", existing == null ? "" : String.valueOf(existing.lng),
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        EditText radius = input(activity, "Raio em metros (ex.: 100)",
                existing == null ? "100" : String.valueOf((int) existing.radiusM), InputType.TYPE_CLASS_NUMBER);
        Switch enabled = new Switch(activity);
        enabled.setText("Zona ativa");
        enabled.setChecked(existing == null || existing.enabled);

        Button useGps = new Button(activity);
        useGps.setText("Usar GPS atual");
        useGps.setOnClickListener(v -> {
            Location loc = activity.lastKnownLocation();
            if (loc == null) {
                Toast.makeText(activity, "GPS sem posição recente", Toast.LENGTH_SHORT).show();
            } else {
                lat.setText(String.format(Locale.ROOT, "%.6f", loc.getLatitude()));
                lng.setText(String.format(Locale.ROOT, "%.6f", loc.getLongitude()));
            }
        });

        form.addView(name);
        form.addView(useGps);
        form.addView(lat);
        form.addView(lng);
        form.addView(radius);
        form.addView(enabled);

        AlertDialog.Builder dlg = new AlertDialog.Builder(activity)
                .setTitle(existing == null ? "Nova zona segura" : "Editar zona segura")
                .setView(form)
                .setPositiveButton("Salvar", (d, w) -> {
                    try {
                        double la = Double.parseDouble(lat.getText().toString().trim().replace(',', '.'));
                        double lo = Double.parseDouble(lng.getText().toString().trim().replace(',', '.'));
                        double rad = Double.parseDouble(radius.getText().toString().trim().replace(',', '.'));
                        store.saveZone(new AutomationStore.SafeZone(
                                existing == null ? 0 : existing.id,
                                name.getText().toString(), la, lo, rad, enabled.isChecked(),
                                existing == null ? System.currentTimeMillis() : existing.createdAt));
                        activity.refreshSection();
                    } catch (Exception e) {
                        Toast.makeText(activity, "Verifique nome, coordenadas e raio", Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Cancelar", null);
        if (existing != null) {
            dlg.setNeutralButton("Remover", (d, w) -> {
                store.deleteZone(existing.id);
                activity.refreshSection();
            });
        }
        dlg.show();
    }

    private static void editRuleDialog(MainActivity activity, AutomationStore store,
                                       List<AutomationStore.SafeZone> zones, AutomationStore.AutomationRule existing) {
        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        int pad = ThemeViews.dp(form, 16);
        form.setPadding(pad, pad, pad, pad);

        EditText name = input(activity, "Nome da regra", existing == null ? "" : existing.name, InputType.TYPE_CLASS_TEXT);
        LocalAutomationEngine.TriggerType[] triggers = LocalAutomationEngine.TriggerType.values();
        LocalAutomationEngine.ActionType[] actions = LocalAutomationEngine.ActionType.values();

        final int[] trigIdx = {0};
        final int[] actIdx = {0};
        final int[] zoneIdx = {0};
        if (existing != null) {
            for (int i = 0; i < triggers.length; i++) if (triggers[i].name().equals(existing.triggerType)) trigIdx[0] = i;
            for (int i = 0; i < actions.length; i++) if (actions[i].name().equals(existing.actionType)) actIdx[0] = i;
            if (existing.zoneId != null) {
                for (int i = 0; i < zones.size(); i++) if (zones.get(i).id == existing.zoneId) zoneIdx[0] = i + 1;
            }
        }

        Button trigBtn = new Button(activity);
        trigBtn.setText("Gatilho: " + triggers[trigIdx[0]].label);
        trigBtn.setOnClickListener(v -> {
            String[] labels = new String[triggers.length];
            for (int i = 0; i < triggers.length; i++) labels[i] = triggers[i].label;
            new AlertDialog.Builder(activity).setTitle("Gatilho")
                    .setSingleChoiceItems(labels, trigIdx[0], (d, i) -> {
                        trigIdx[0] = i;
                        trigBtn.setText("Gatilho: " + triggers[i].label);
                        d.dismiss();
                    }).show();
        });

        Button zoneBtn = new Button(activity);
        String[] zoneLabels = new String[zones.size() + 1];
        zoneLabels[0] = "Qualquer zona ativa";
        for (int i = 0; i < zones.size(); i++) zoneLabels[i + 1] = zones.get(i).name;
        zoneBtn.setText("Zona: " + zoneLabels[Math.min(zoneIdx[0], zoneLabels.length - 1)]);
        zoneBtn.setOnClickListener(v -> new AlertDialog.Builder(activity).setTitle("Zona segura")
                .setSingleChoiceItems(zoneLabels, zoneIdx[0], (d, i) -> {
                    zoneIdx[0] = i;
                    zoneBtn.setText("Zona: " + zoneLabels[i]);
                    d.dismiss();
                }).show());

        EditText value = input(activity, "Valor da ação",
                existing == null ? String.valueOf(actions[actIdx[0]].min) : String.valueOf(existing.actionValue),
                InputType.TYPE_CLASS_NUMBER);

        Button actBtn = new Button(activity);
        actBtn.setText("Ação: " + actions[actIdx[0]].label);
        actBtn.setOnClickListener(v -> {
            String[] labels = new String[actions.length];
            for (int i = 0; i < actions.length; i++) labels[i] = actions[i].label;
            new AlertDialog.Builder(activity).setTitle("Ação")
                    .setSingleChoiceItems(labels, actIdx[0], (d, i) -> {
                        actIdx[0] = i;
                        actBtn.setText("Ação: " + actions[i].label);
                        value.setText(String.valueOf(actions[i].min));
                        d.dismiss();
                    }).show();
        });

        EditText cooldown = input(activity, "Cooldown mínimo (s, >= 60)",
                existing == null ? "60" : String.valueOf(existing.cooldownSec), InputType.TYPE_CLASS_NUMBER);

        Switch dryRun = new Switch(activity);
        dryRun.setText("Dry-run (apenas registrar, sem atuar)");
        dryRun.setChecked(existing == null || existing.dryRun);

        Switch enabled = new Switch(activity);
        enabled.setText("Regra ativada");
        enabled.setChecked(existing != null && existing.enabled);

        form.addView(name);
        form.addView(trigBtn);
        form.addView(zoneBtn);
        form.addView(actBtn);
        form.addView(value);
        form.addView(cooldown);
        form.addView(dryRun);
        form.addView(enabled);

        AlertDialog.Builder dlg = new AlertDialog.Builder(activity)
                .setTitle(existing == null ? "Nova regra" : "Editar regra")
                .setView(form)
                .setPositiveButton("Salvar", (d, w) -> {
                    try {
                        LocalAutomationEngine.TriggerType tt = triggers[trigIdx[0]];
                        LocalAutomationEngine.ActionType at = actions[actIdx[0]];
                        int val = Integer.parseInt(value.getText().toString().trim());
                        if (val < at.min || val > at.max) {
                            Toast.makeText(activity, "Valor fora da faixa (" + at.min + "–" + at.max + ")", Toast.LENGTH_LONG).show();
                            return;
                        }
                        int cd = Math.max(AutomationStore.MIN_COOLDOWN_SEC,
                                Integer.parseInt(cooldown.getText().toString().trim()));
                        Long zId = (tt.usesZone && zoneIdx[0] > 0 && zoneIdx[0] <= zones.size())
                                ? zones.get(zoneIdx[0] - 1).id : null;
                        store.saveRule(new AutomationStore.AutomationRule(
                                existing == null ? 0 : existing.id,
                                name.getText().toString(), tt.name(), zId, at.name(), val,
                                dryRun.isChecked(), enabled.isChecked(), cd,
                                existing == null ? 0 : existing.lastTriggeredAt));
                        activity.refreshSection();
                    } catch (Exception e) {
                        Toast.makeText(activity, "Verifique nome, valor e cooldown", Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Cancelar", null);
        if (existing != null) {
            dlg.setNeutralButton("Remover", (d, w) -> {
                store.deleteRule(existing.id);
                activity.refreshSection();
            });
        }
        dlg.show();
    }

    private static void showLogDialog(MainActivity activity, AutomationStore store) {
        List<AutomationStore.AutomationLogEntry> entries = store.listLogs(40);
        StringBuilder sb = new StringBuilder();
        SimpleDateFormat fmt = new SimpleDateFormat("dd/MM HH:mm:ss", Locale.ROOT);
        if (entries.isEmpty()) {
            sb.append("Nenhum evento registrado ainda.");
        } else {
            for (AutomationStore.AutomationLogEntry e : entries) {
                sb.append(fmt.format(new Date(e.ts))).append(" · ").append(e.triggerSummary)
                        .append("\n  ").append(e.actionSummary)
                        .append("\n  → ").append(e.result).append("\n\n");
            }
        }
        new AlertDialog.Builder(activity)
                .setTitle("Histórico de automações")
                .setMessage(sb.toString().trim())
                .setPositiveButton("Fechar", null)
                .show();
    }

    private static EditText input(MainActivity a, String hint, String text, int type) {
        EditText e = new EditText(a);
        e.setHint(hint);
        e.setText(text);
        e.setInputType(type);
        return e;
    }

    private static void addSectionHeader(LinearLayout parent, String title, ThemeManager.Palette p) {
        TextView tv = new TextView(parent.getContext());
        tv.setText(title);
        tv.setTextSize(16);
        tv.setTextColor(p.accent);
        tv.setPadding(ThemeViews.dp(parent, 6), ThemeViews.dp(parent, 14), ThemeViews.dp(parent, 6), ThemeViews.dp(parent, 6));
        parent.addView(tv);
    }

    private static void addNote(LinearLayout parent, String text, ThemeManager.Palette p) {
        TextView tv = new TextView(parent.getContext());
        tv.setText(text);
        tv.setTextSize(13);
        tv.setTextColor(p.muted);
        tv.setPadding(ThemeViews.dp(parent, 6), ThemeViews.dp(parent, 4), ThemeViews.dp(parent, 6), ThemeViews.dp(parent, 8));
        parent.addView(tv);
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
