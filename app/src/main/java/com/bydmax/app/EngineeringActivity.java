package com.bydmax.app;

import android.app.*;
import android.content.*;
import android.media.MediaScannerConnection;
import android.graphics.Typeface;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.concurrent.atomic.AtomicBoolean;
import static com.bydmax.app.EngineeringService.*;

public final class EngineeringActivity extends Activity {
    private TextView status,body;
    private Button start;
    private int tab;
    private EngineeringSession tracked;
    private boolean exportWhenStopped;
    private long requestedStart;
    private ThemeManager.Palette palette;
    private final Handler main=new Handler(Looper.getMainLooper());
    private static final AtomicBoolean exporting=new AtomicBoolean();
    private final Runnable refresh=new Runnable(){
        public void run(){
            if(exportWhenStopped && !busy()){
                exportWhenStopped=false;
                if(last!=null && last.start==requestedStart)export();
                else toast("Sessão alterada. Confira a coleta antes de exportar.");
            }
            EngineeringSession s=last;
            EngineeringService service=live();
            if(s!=null && s!=tracked && service!=null){
                tracked=s; EngineeringService.focus(EngineeringActivity.this,hasWindowFocus());
            }
            start.setEnabled(!exporting.get() && !exportWhenStopped && (s==null || !busy() || !s.stopping));
            start.setText(exporting.get()?"Exportando…":service==null?"Iniciar":"Encerrar");
            status.setText(s==null?"Engenharia · Resumo ao vivo":s.summary()+"  "+s.probe.status);
            String text=s==null?"Inicie uma sessão com o veículo estacionado. Exportar ZIP também recupera a última sessão em disco.":s.display(tab,"",100);
            if(!text.contentEquals(body.getText()))body.setText(tab==0 && s!=null?links(s,text):text);
            main.postDelayed(this,500);
        }
    };
    private CharSequence links(EngineeringSession session,String text){
        android.text.SpannableString result=new android.text.SpannableString(text);
        int start=0;
        for(String line:text.split("\n")){
            String detail=session.detail(line);
            if(detail!=null)result.setSpan(new android.text.style.ClickableSpan(){
                @Override public void updateDrawState(@androidx.annotation.NonNull android.text.TextPaint paint){
                    paint.setColor(palette.text);
                    paint.setUnderlineText(false);
                }
                @Override public void onClick(View view){
                    new AlertDialog.Builder(EngineeringActivity.this).setTitle("Detalhes da leitura")
                            .setMessage(line+"\n\n"+detail).setPositiveButton("Fechar",null).show();
                }
            },start,start+line.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            start+=line.length()+1;
        }
        return result;
    }
    private void toast(String msg){Toast.makeText(getApplicationContext(),msg,Toast.LENGTH_LONG).show();}
    private int dp(int v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private LinearLayout row(LinearLayout root){
        LinearLayout row=new LinearLayout(this);root.addView(row,-1,-2);return row;
    }
    private Button button(LinearLayout parent,String name,Runnable callback){
        Button b=new Button(this);
        b.setAllCaps(false);b.setText(name);b.setPadding(2,0,2,0);b.setTextSize(14);
        b.setAutoSizeTextTypeUniformWithConfiguration(10,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        ThemeViews.button(b,palette);
        b.setOnClickListener(v->callback.run());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(48),1);
        lp.setMargins(dp(2),dp(2),dp(2),dp(2));parent.addView(b,lp);return b;
    }
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);
        palette=new ThemeManager(this).resolve(getResources().getConfiguration().uiMode);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(palette.surface);root.setPadding(dp(10),dp(6),dp(10),dp(8));
        setContentView(root);
        status=new TextView(this);status.setTextColor(palette.text);status.setTextSize(16);
        LinearLayout controls=row(root);
        button(controls,"Voltar",this::finish);
        start=button(controls,"Iniciar",()->{
            if(exporting.get() || exportWhenStopped){toast("Aguarde o ZIP ser salvo");return;}
            EngineeringService service=live();
            if(service!=null){service.stopCapture();return;}
            if(busy()){toast("Aguardando a leitura anterior");return;}
            Runnable begin=()->{
                if(busy() || exporting.get() || exportWhenStopped)return;
                body.setText(R.string.engineering_starting_session);
                startForegroundService(new Intent(this,EngineeringService.class));
            };
            if(last==null)begin.run();
            else new AlertDialog.Builder(this).setMessage("Substituir a sessão anterior? Exporte o ZIP antes de continuar.")
                    .setNegativeButton("Cancelar",null).setPositiveButton("Nova sessão",(d,i)->begin.run()).show();
        });
        button(controls,"Marcar",this::marker);
        button(controls,"Exportar ZIP",this::export);
        button(controls,"Sonda",()->BodyPanel.open(this,true));
        button(controls,"Mais ▾",this::more);
        root.addView(status,-1,-2);
        ScrollView scroll=new ScrollView(this);body=new TextView(this);
        body.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
        body.setTextColor(palette.text);body.setTypeface(Typeface.MONOSPACE);body.setTextSize(14);
        body.setPadding(dp(5),dp(8),dp(5),dp(80));body.setLineSpacing(dp(3),1);
        scroll.addView(body,-1,-2);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        if(saved!=null){
            requestedStart=saved.getLong("requestedStart");
            tab=saved.getInt("tab")==2?2:0;
            exportWhenStopped=saved.getBoolean("export");
        }
        if(ValetManager.shared(this).isActive()){
            ValetUi.requireUnlock(this,ValetManager.shared(this),()->{},this::finish);
        }
    }
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);
        out.putInt("tab",tab);
        out.putBoolean("export",exportWhenStopped);
        out.putLong("requestedStart",requestedStart);
    }
    @Override protected void onResume(){super.onResume();refresh.run();}
    @Override protected void onPause(){main.removeCallbacks(refresh);super.onPause();}
    private EngineeringService activeService(){
        EngineeringService service=live();
        if(service!=null && !service.data.stopping && !service.data.ended)return service;
        toast("Inicie a sessão primeiro");
        return null;
    }
    private void capture(int which){
        EngineeringService service=activeService();
        if(service==null)return;
        EngineeringSession session=service.data;
        synchronized(session){
            if(which==2 && session.a.isEmpty()){toast("Capture A primeiro");return;}
        }
        if(service.collector.request.compareAndSet(0,which)){session.liveComparison(false);showPage(2);toast("Captura solicitada");}
        else toast("Aguarde a captura atual");
    }
    private void showPage(int page){
        tab=page;
        body.setText("");
        ((ScrollView)body.getParent()).scrollTo(0,0);
    }
    private void more(){
        EngineeringService service=live();
        String[] items={service!=null && service.data.paused?"Retomar":"Pausar",
                service!=null && service.floating?"Ocultar":"Flutuante","Comparar A/B","Sonda A/C"};
        new AlertDialog.Builder(this).setTitle("Engenharia").setItems(items,(d,i)->{
            switch(i){
                case 0: { EngineeringService cur=activeService(); if(cur!=null)cur.togglePause(); break; }
                case 1: { EngineeringService cur=activeService(); if(cur!=null)cur.floating=!cur.floating; break; }
                case 2: compare(); break;
                case 3: probe(); break;
            }
        }).show();
    }
    private void compare(){
        String[] options={"Capturar A","Capturar B","Ao vivo","Limpar"};
        new AlertDialog.Builder(this).setTitle("Comparar A/B").setItems(options,(d,i)->{
            if(i<2){capture(i+1);return;}
            if(i==2 && activeService()==null)return;
            if(last!=null)last.liveComparison(i==2);
            showPage(i==2?2:0);
        }).show();
    }
    private void probe(){
        EngineeringService service=activeService();
        if(service==null || service.data.paused){toast("Inicie ou retome a coleta");return;}
        EngineeringSession session=service.data;
        new AlertDialog.Builder(this).setTitle("Alterar o A/C real em +1 °C?")
            .setMessage("Uma tentativa no motorista. Com SYNC, o passageiro também pode mudar. Estacione em P e mantenha o A/C ligado. Não há reversão automática.")
            .setNegativeButton("Cancelar",null).setPositiveButton("Aplicar uma vez",(d,i)->{
                EngineeringService cur=activeService();
                if(cur==null || cur.data!=session || session.paused || session.stopping)return;
                if(!session.probe.request(android.os.SystemClock.elapsedRealtime()))toast("Solicitação em andamento ou tentativa já utilizada");
            }).show();
    }
    private void marker(){
        if(activeService()==null)return;
        String[] items={"Vidro","Porta","Climatização","Câmbio","Energia","Áudio","Outra observação"};
        new AlertDialog.Builder(this).setTitle("Marcar evento")
                .setNeutralButton("Não detectou",(dialog,which)->{
                    EngineeringService cur=activeService();
                    if(cur!=null){cur.missed();toast("Registrado · nova captura solicitada");}
                }).setItems(items,(d,i)->{
            EngineeringService cur=activeService();
            if(cur==null)return;
            if(i<items.length-1){cur.mark(items[i]);toast("Evento marcado");return;}
            EditText input=new EditText(this);input.setHint("Sem dados pessoais");input.setSingleLine();
            new AlertDialog.Builder(this).setTitle("Observação").setView(input).setPositiveButton("Salvar",(dialog,w)->{
                EngineeringService activeNow=activeService();
                if(activeNow!=null)activeNow.mark(input.getText().toString().replaceAll("(?i)([0-9a-f]{2}[:-]){5}[0-9a-f]{2}|[a-z0-9]{17,}","[oculto]")
                        .replaceAll("\\p{Cntrl}"," ").trim().replaceFirst("(?s)^(.{0,160}).*$","$1"));
            }).show();
        }).show();
    }
    private void export(){
        EngineeringSession s=last;
        if(busy()){
            if(live()==null){toast("Aguardando a última leitura");return;}
            new AlertDialog.Builder(this).setMessage("Encerrar a sessão e exportar o ZIP após a captura final?")
                    .setNegativeButton("Cancelar",null).setPositiveButton("Encerrar e exportar",(d,i)->{
                        if(s==null || last!=s){toast("Sessão alterada");return;}
                        requestedStart=s.start;
                        exportWhenStopped=true;
                        EngineeringService cur=live();
                        if(cur!=null)cur.stopCapture();
                    }).show();
            return;
        }
        if(!exporting.compareAndSet(false,true)){toast("Exportando…");return;}
        new Thread(()->{
            try {
                String build="BYD Max "+BuildConfig.VERSION_NAME+" ("+BuildConfig.VERSION_CODE+") · "+BuildConfig.BUILD_TYPE+
                        "\nFirmware "+Build.VERSION.INCREMENTAL+"\nAPK SHA-256 "+digest();
                File folder=getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
                File file;
                if(s==null){
                    File dir=EngineeringJournal.latest(getFilesDir());
                    if(dir==null){runOnUiThread(()->toast("Sem sessão recuperável"));return;}
                    file=EngineeringJournal.export(dir,folder,"Sessão recuperada · exportador "+build);
                }else{
                    if(s.journal==null)throw new EngineeringJournal.EmptySession();
                    file=s.save(folder,build);
                }
                EngineeringDigest.save(this,file);
                long kb=(file.length()+1023)/1024;
                MediaScannerConnection.scanFile(this,new String[]{file.getAbsolutePath()},
                        new String[]{"application/zip"},null);
                runOnUiThread(()->toast("ZIP salvo · "+kb+" KB · "+file.getAbsolutePath()));
            } catch(EngineeringJournal.EmptySession empty){
                runOnUiThread(()->toast("Sessão sem leituras. Aguarde a captura inicial antes de encerrar. Nenhum ZIP foi exportado."));
            } catch(Exception error){runOnUiThread(()->toast("Falha ao salvar ZIP · "+error.getClass().getSimpleName()));}
            finally{exporting.set(false);}
        },"engineering-zip").start();
    }
    private String digest() throws Exception {
        java.security.MessageDigest hash=java.security.MessageDigest.getInstance("SHA-256");
        try(java.io.InputStream in=new java.io.FileInputStream(getPackageCodePath())){
            byte[] buf=new byte[32768];int n;
            while((n=in.read(buf))!=-1)hash.update(buf,0,n);
        }
        return String.format(java.util.Locale.ROOT,"%064x",new java.math.BigInteger(1,hash.digest()));
    }

    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        EngineeringService.focus(this,focused);
    }
    @Override public boolean dispatchKeyEvent(android.view.KeyEvent event){
        EngineeringService.observeKey(this,event);
        return super.dispatchKeyEvent(event);
    }
}
