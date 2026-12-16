package com.bydmax.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.media.MediaScannerConnection;
import android.os.Bundle;
import android.os.Environment;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.*;

public final class AdbLabActivity extends Activity {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private ThemeManager.Palette colors;
    private TextView status, report;
    private ScrollView resultPanel;
    private Button back, test, brightness, clear, export;
    private CompletableFuture<String> writing;
    private String previousReport;
    private Future<?> pending;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Configuration config = getResources().getConfiguration();
        colors = new ThemeManager(this).resolve(config.uiMode);
        LinearLayout root = new LinearLayout(this);
        root.setBackgroundColor(colors.surface);
        boolean landscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE;
        root.setOrientation(landscape ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        setContentView(root);

        LinearLayout guide = panel(root, landscape, 3);
        back = button(guide, "Voltar", this::finish);
        line(guide, "Passo 1 — Ativar ADB sem fio na central DiLink 3.0", true);
        line(guide, "Com o carro parado, abra Configurações → Sistema → Versão. No menu oculto de desenvolvedor ou no menu de testes, ative Wireless ADB / Depuração ADB. Alguns firmwares bloqueiam a porta 5555.", false);
        line(guide, "Use uma rede de confiança e desative a depuração ao terminar.", false);
        line(guide, "Passo 2 — Conectar e autorizar na tela", true);
        line(guide, "Na 1ª conexão, aceite o pop-up 'Permitir depuração USB?' marcando 'Sempre permitir'", false);
        test = button(guide, "Testar conexão ADB", () -> {
            report.setText("");
            status.setText("Conectando • 127.0.0.1:5555");
            submit(() -> {
                String result = AdbLabProbe.run(getFilesDir(), message -> ui(() -> status.setText(message)));
                ui(() -> report.setText(result));
            });
        });
        status = line(guide, "Pronto • 127.0.0.1:5555", false);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        line(guide, "Com o carro parado, teste uma mudança de 10 níveis por 1,5 s. Mantenha o ADB conectado até confirmar a restauração.", false);
        brightness = button(guide, "Testar escrita segura (Brilho)", () -> {
            File files = getFilesDir();
            followBrightness(report.getText().toString(),
                CompletableFuture.supplyAsync(() -> AdbLabProbe.brightness(files), IO));
        });
        clear = button(guide, "Limpar chave RSA", this::confirmClear);

        LinearLayout results = panel(root, landscape, 2);
        resultPanel = (ScrollView) results.getParent();
        line(results, "Passo 3 — Resultado e exportação", true);
        export = button(results, "Exportar relatório TXT", () -> {
            String snapshot = report.getText().toString();
            submit(() -> save(snapshot));
        });
        export.setEnabled(false);
        report = line(results, "", false);
        report.setTypeface(Typeface.MONOSPACE);
        report.setTextIsSelectable(true);
        report.setHint("Os resultados dos testes aparecerão aqui.");
        report.setHintTextColor(colors.text);
        Object retained = getLastNonConfigurationInstance();
        if (retained instanceof WriteState) {
            WriteState stateBeforeRotation = (WriteState) retained;
            followBrightness(stateBeforeRotation.report, stateBeforeRotation.task);
        } else if (retained instanceof String) {
            report.setText((String) retained);
            busy(false);
        }
    }

    // Rotation must not cancel the finally block or launch a second write.
    private static final class WriteState {
        final String report;
        final CompletableFuture<String> task;
        WriteState(String report, CompletableFuture<String> task) {
            this.report = report;
            this.task = task;
        }
    }

    @Override public Object onRetainNonConfigurationInstance() {
        return writing == null ? report.getText().toString() : new WriteState(previousReport, writing);
    }

    private void followBrightness(String previous, CompletableFuture<String> task) {
        previousReport = previous;
        writing = task;
        busy(true);
        report.setText(previous);
        status.setText("Testando brilho • aguarde a restauração…");
        task.whenComplete((result, error) -> ui(() -> {
            String message = error == null ? result : "ERRO • Confira o brilho na central.";
            report.setText(previous.isEmpty() ? message : previous + "\n\n" + message);
            status.setText(message.split("\n", 2)[0]);
            resultPanel.post(() -> resultPanel.smoothScrollTo(0, report.getBottom()));
            writing = null;
            previousReport = null;
            busy(false);
        }));
    }

    private LinearLayout panel(LinearLayout root, boolean wide, int weight) {
        ScrollView scroll = new ScrollView(this);
        root.addView(scroll, new LinearLayout.LayoutParams(wide ? 0 : -1, wide ? -1 : 0, weight));
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = ThemeViews.dp(box, 16);
        box.setPadding(pad, pad, pad, pad);
        scroll.addView(box);
        return box;
    }

    private TextView line(LinearLayout parent, String text, boolean heading) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(heading ? 21 : 16);
        view.setTextColor(heading ? colors.accent : colors.text);
        if (heading) view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setPadding(0, ThemeViews.dp(view, 8), 0, ThemeViews.dp(view, 8));
        parent.addView(view);
        return view;
    }

    private Button button(LinearLayout parent, String text, Runnable action) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setOnClickListener(v -> action.run());
        ThemeViews.button(b, colors);
        parent.addView(b);
        return b;
    }

    private void confirmClear() {
        new AlertDialog.Builder(this).setTitle("Limpar chave RSA?")
            .setMessage("A próxima conexão exigirá uma nova autorização na central.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Limpar", (d, i) -> submit(() -> {
                AdbLabClient.clear(getFilesDir());
                ui(() -> {
                    report.setText("");
                    status.setText("Chave removida. Teste novamente para autorizar.");
                });
            })).show();
    }

    private void save(String text) throws IOException {
        File dir = getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
        if (dir == null) throw new IOException();
        File file = new File(dir, "bydmax-adb-lab-" + System.currentTimeMillis() + ".txt");
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(bytes);
            out.flush();
            out.getFD().sync();
        }
        DiagnosticFile.verify(file, bytes);
        MediaScannerConnection.scanFile(this, new String[]{file.getPath()}, new String[]{"text/plain"}, null);
        String message = String.format(Locale.getDefault(), "Documents/%s • %.2f KB", file.getName(), file.length()/1024.0);
        ui(() -> Toast.makeText(this, message, Toast.LENGTH_LONG).show());
    }

    private interface Job { void run() throws IOException; }

    private void submit(Job job) {
        busy(true);
        pending = IO.submit(() -> {
            try {
                job.run();
            } catch (Exception e) {
                ui(() -> status.setText("ERRO • Falha na operação (" + e.getClass().getSimpleName() + ")"));
            } finally {
                ui(() -> busy(false));
            }
        });
    }

    private void busy(boolean active) {
        back.setEnabled(writing == null);
        brightness.setEnabled(!active);
        test.setEnabled(!active);
        clear.setEnabled(!active);
        export.setEnabled(!active && report.length() > 0);
        export.setAlpha(export.isEnabled() ? 1f : 0.5f);
    }

    private void ui(Runnable update) {
        runOnUiThread(() -> { if (!isDestroyed() && !isFinishing()) update.run(); });
    }

    @Override protected void onDestroy() {
        if (pending != null) pending.cancel(true);
        super.onDestroy();
    }
}
