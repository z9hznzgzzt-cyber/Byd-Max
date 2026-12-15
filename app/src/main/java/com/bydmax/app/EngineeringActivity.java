package com.bydmax.app;

import android.app.*;
import android.content.*;
import android.graphics.Typeface;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.concurrent.atomic.AtomicBoolean;
import static com.bydmax.app.EngineeringService.*;

public final class EngineeringActivity extends Activity {
    private TextView status,body;
    private Button start,pause,overlay,freeze;
    private EditText filter;
    private int quick;
    private int tab;
    private EngineeringSession tracked;
    private boolean exportWhenStopped,frozen,onlyNew;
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
            if(s!=null && s!=tracked && live!=null){
                tracked=s; EngineeringService.focus(EngineeringActivity.this,hasWindowFocus());
            }
            start.setEnabled(!exporting.get() && !exportWhenStopped && (s==null || !busy() || !s.stopping));
            start.setText(exporting.get()?"Exportando…":live==null?"Iniciar":"Encerrar");
            pause.setText(s!=null && s.paused?"Retomar":"Pausar");
            overlay.setText(live!=null && live.floating?"Ocultar":"Flutuante");

            status.setText(s==null?"Engenharia · sonda de A/C manual":s.summary()+"  "+s.probe.status);
            if(frozen){main.postDelayed(this,500);return;}
            String text=s==null?"Inicie uma sessão com o veículo estacionado. Exportar ZIP também recupera a última sessão em disco.":s.display(tab,filter.getText().toString(),100,onlyNew,quick);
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
                @Override public void updateDrawState(android.text.TextPaint paint){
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
        root.addView(status,-1,-2);
        LinearLayout controls=row(root);
        button(controls,"Voltar",this::finish);
        start=button(controls,"Iniciar",()->{
            if(exporting.get() || exportWhenStopped){toast("Aguarde o ZIP ser salvo");return;}
            if(live!=null){live.stopCapture();return;}
            if(busy()){toast("Aguardando a leitura anterior");return;}
            Runnable begin=()->{
                if(busy() || exporting.get() || exportWhenStopped)return;
                frozen=false;freeze.setText("Congelar");
                body.setText("Iniciando nova sessão…");
                startForegroundService(new Intent(this,EngineeringService.class));
            };
            if(last==null)begin.run();
            else new AlertDialog.Builder(this).setMessage("Substituir a sessão anterior? Exporte o ZIP antes de continuar.")
                    .setNegativeButton("Cancelar",null).setPositiveButton("Nova sessão",(d,i)->begin.run()).show();
        });
        pause=button(controls,"Pausar",()->{if(active())live.togglePause();});
        button(controls,"Não detectou",()->{if(active()){live.missed();toast("Registrado · nova captura solicitada");}});
        overlay=button(controls,"Flutuante",()->{if(active())live.floating=!live.floating;});
        LinearLayout tabs=row(root);
        String[] sections={"Monitor","Sinais","Comparador","Dispositivos","Testes"};
        for(int i=0;i<sections.length;i++){
            int page=i;button(tabs,sections[i],()->{tab=page;frozen=false;freeze.setText("Congelar");body.setText("");});
        }
        LinearLayout actions=row(root);
        button(actions,"A/C +1 °C",()->{
            if(!active() || live.data.paused){toast("Inicie ou retome a coleta");return;}
            EngineeringSession session=live.data;
            new AlertDialog.Builder(this).setTitle("Alterar o A/C real em +1 °C?")
                .setMessage("Uma tentativa no motorista. Com SYNC, o passageiro também pode mudar. Estacione em P e mantenha o A/C ligado. Não há reversão automática.")
                .setNegativeButton("Cancelar",null).setPositiveButton("Aplicar uma vez",(d,i)->{
                    if(!active() || live.data!=session || session.paused || session.stopping)return;
                    if(!session.probe.request(android.os.SystemClock.elapsedRealtime()))toast("Solicitação em andamento ou tentativa já utilizada");
                }).show();
        });
        button(actions,"Capturar A",()->capture(1));button(actions,"Capturar B",()->capture(2));
        button(actions,"Marcar",this::marker);button(actions,"Exportar ZIP",this::export);
        button(actions,"Ao vivo",()->{
            if(!active())return;
            last.liveComparison(true);
            tab=2;frozen=false;freeze.setText("Congelar");
        });
        button(actions,"Limpar",()->{
            if(last!=null)last.liveComparison(false);
            frozen=false;freeze.setText("Congelar");
        });
        LinearLayout search=row(root);
        quick=saved==null?0:saved.getInt("quick");
        String[] options={"Todos","Só mudaram","Desconhecidos disponíveis","Indisponíveis/Restritos"};
        Button quickFilter=button(search,"Sinais · "+options[quick],()->{});
        quickFilter.setOnClickListener(v->new AlertDialog.Builder(this).setItems(options,(dialog,i)->{
            quick=i;quickFilter.setText("Sinais · "+options[i]);
            tab=1;frozen=false;freeze.setText("Congelar");
        }).show());
        filter=new EditText(this);filter.setSingleLine();filter.setTextColor(palette.text);
        filter.setHintTextColor(palette.muted);filter.setHint("Sinal, método ou @domínio");
        search.addView(filter,new LinearLayout.LayoutParams(0,dp(48),3));
        String[] domains={"Todos","ac","bodywork","light","audio","energy","charging","gearbox","setting","doorlock","radio","statistic","radar","tyre","speed","android","multimedia"};
        button(search,"Domínio",()->new AlertDialog.Builder(this).setItems(domains,(d,i)->{
            filter.setText(i==0?"":"@"+domains[i]);tab=0;frozen=false;
        }).show());
        onlyNew=saved!=null && saved.getBoolean("onlyNew");
        Button mode=button(search,onlyNew?"Só novos":"Todos",()->{});
        mode.setOnClickListener(v->{
            onlyNew=!onlyNew;
            mode.setText(onlyNew?"Só novos":"Todos");
            tab=0;frozen=false;freeze.setText("Congelar");
        });
        freeze=button(search,"Congelar",()->{});
        freeze.setOnClickListener(v->{frozen=!frozen;freeze.setText(frozen?"Atualizar":"Congelar");});
        ScrollView scroll=new ScrollView(this);body=new TextView(this);
        body.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
        body.setTextColor(palette.text);body.setTypeface(Typeface.MONOSPACE);body.setTextSize(14);
        body.setPadding(dp(5),dp(8),dp(5),dp(80));body.setLineSpacing(dp(3),1);
        scroll.addView(body,-1,-2);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        if(saved!=null){requestedStart=saved.getLong("requestedStart");tab=saved.getInt("tab");exportWhenStopped=saved.getBoolean("export");filter.setText(saved.getString("filter"));}
        root.setFocusableInTouchMode(true);root.requestFocus();
    }
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);out.putInt("quick",quick);out.putBoolean("onlyNew",onlyNew);out.putInt("tab",tab);out.putBoolean("export",exportWhenStopped);out.putLong("requestedStart",requestedStart);out.putString("filter",filter.getText().toString());
    }
    @Override protected void onResume(){super.onResume();refresh.run();}
    @Override protected void onPause(){main.removeCallbacks(refresh);super.onPause();}
    private boolean active(){if(live!=null && !live.data.stopping && !live.data.ended)return true;toast("Inicie a sessão primeiro");return false;}
    private void capture(int which){
        if(!active())return;
        synchronized(last){
            if(which==2 && last.a.isEmpty()){toast("Capture A primeiro");return;}
        }
        if(live.collector.request.compareAndSet(0,which)){last.liveComparison(false);tab=2;toast("Captura solicitada");}
        else toast("Aguarde a captura atual");
    }
    private void marker(){
        if(!active())return;
        String[] items={"Vidro","Porta","Climatização","Câmbio","Energia","Áudio","Outra observação"};
        new AlertDialog.Builder(this).setTitle("Marcar evento").setItems(items,(d,i)->{
            if(!active())return;
            if(i<items.length-1){live.mark(items[i]);toast("Evento marcado");return;}
            EditText input=new EditText(this);input.setHint("Sem dados pessoais");input.setSingleLine();
            new AlertDialog.Builder(this).setTitle("Observação").setView(input).setPositiveButton("Salvar",(dialog,w)->{
                if(active())live.mark(input.getText().toString().replaceAll("(?i)([0-9a-f]{2}[:-]){5}[0-9a-f]{2}|[a-z0-9]{17,}","[oculto]")
                        .replaceAll("[\\p{Cntrl}]"," ").trim().replaceFirst("(?s)^(.{0,160}).*$","$1"));
            }).show();
        }).show();
    }
    private void export(){
        EngineeringSession s=last;
        if(busy()){
            if(live==null){toast("Aguardando a última leitura");return;}
            new AlertDialog.Builder(this).setMessage("Encerrar a sessão e exportar o ZIP após a captura final?")
                    .setNegativeButton("Cancelar",null).setPositiveButton("Encerrar e exportar",(d,i)->{
                        if(s==null || last!=s){toast("Sessão alterada");return;}
                        requestedStart=s.start;
                        exportWhenStopped=true;
                        if(live!=null)live.stopCapture();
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
                runOnUiThread(()->toast("ZIP salvo em "+file.getAbsolutePath()));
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
