package com.bydmax.app;

import android.app.*;
import android.content.*;
import android.database.*;
import android.database.sqlite.SQLiteDatabase;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.math.BigDecimal;
import java.text.*;
import java.util.*;

final class Journal {
    final MainActivity host;
    final UnitManager units;
    final SharedPreferences prefs;
    final LinearLayout center;
    private int period=1, ticket, limit=30;
    private boolean logs;
    private ThemeManager.Palette colors;
    interface Job { void run(SQLiteDatabase db); }

    Journal(MainActivity host) {
        this.host=host;
        units=new UnitManager(host);
        prefs=units.prefs;
        center=host.findViewById(R.id.energy_center);
    }

    void write(Job task) {
        BydMaxDatabase.IO.execute(() -> {
            try(BydMaxDatabase helper=new BydMaxDatabase(host)) {
                task.run(helper.getWritableDatabase());
                host.runOnUiThread(() -> { if (!host.isDestroyed()) host.updateTrips(); });
            } catch (RuntimeException error) { failed(); }
        });
    }

    void failed() {
        host.runOnUiThread(() -> Toast.makeText(host,"Falha ao acessar o histórico. Verifique o armazenamento.",Toast.LENGTH_LONG).show());
    }

    void confirm(String message,Runnable yes) {
        new AlertDialog.Builder(host).setMessage(message).setNegativeButton("Cancelar",null)
                .setPositiveButton("Confirmar",(d,w)->yes.run()).show();
    }

    void erase(long id) {
        confirm(id<0 ? "Apagar todos os trajetos e manter os resumos?" : "Apagar as coordenadas desta viagem?",()->{
            Travel.consentSince=android.os.SystemClock.elapsedRealtimeNanos();
            Travel.epoch.incrementAndGet();
            write(db->Travel.erase(db,id));
        });
    }

    void hide() {
        ticket++;
        center.removeAllViews();
        center.setVisibility(View.GONE);
        View pane=host.findViewById(R.id.energy_pane);
        if(pane!=null) pane.setVisibility(View.GONE);
    }

    void refresh() {
        int stamp=++ticket, filter=period, max=limit;
        boolean records=logs;
        center.setVisibility(View.VISIBLE);
        View pane=host.findViewById(R.id.energy_pane);
        if(pane!=null) pane.setVisibility(View.VISIBLE);
        BydMaxDatabase.IO.execute(()->{
            List<Long> ids=new ArrayList<>();
            List<String> titles=new ArrayList<>(), details=new ArrayList<>();
            List<ContentValues> entries=new ArrayList<>();
            DateFormat dates=new SimpleDateFormat(new ThemeManager(host).clock()==ThemeManager.Clock.H12?"dd/MM · hh:mm a":"dd/MM · HH:mm",Locale.US);
            try(BydMaxDatabase helper=new BydMaxDatabase(host)) {
                SQLiteDatabase db=helper.getWritableDatabase();
                if (!TelemetryService.active && !TelemetryService.recording) helper.recoverInterruptedTrip();
                long now=System.currentTimeMillis();
                Travel.prune(db,prefs.getInt("days",0),now);
                try(Cursor c=helper.history()) {
                    while(ids.size()<max && c.moveToNext()) {
                        ids.add(c.getLong(4));
                        titles.add(dates.format(new Date(c.getLong(0))));
                        long sec=c.getLong(1);
                        double km=c.getDouble(2)/1000;
                        details.add(units.format(km)+" · "+sec/60+" min "+sec%60+" s · "+(sec>0?units.speed(km*3600/sec):"—"));
                    }
                }
                Energy.Metrics summary=Energy.metrics(db,units,filter,prefs.getInt("ref",0),now);
                if(records) try(Cursor c=db.rawQuery("SELECT * FROM energy_logs WHERE recorded_at BETWEEN ? AND ? ORDER BY recorded_at DESC,id DESC",
                        new String[]{""+Energy.from(filter,now),""+now})) {
                    while(c.moveToNext()) {
                        ContentValues row=new ContentValues();
                        DatabaseUtils.cursorRowToContentValues(c,row);
                        entries.add(row);
                    }
                }
                host.runOnUiThread(()->{
                    if(host.isDestroyed() || stamp!=ticket) return;
                    show(summary,entries,dates);
                    host.showHistory(ids,titles,details);
                    if(ids.size()==max) button(host.findViewById(R.id.trip_rows),"Ver mais viagens",()->{limit+=30;refresh();});
                });
            } catch(RuntimeException error) { failed(); }
        });
    }

    private Button button(LinearLayout parent,String name,Runnable action) {
        Button b=new Button(host);
        b.setAllCaps(false);
        b.setText(name);
        b.setTextSize(14);
        b.setMinWidth(0);
        b.setOnClickListener(v->action.run());
        ThemeViews.button(b, colors);
        boolean row=parent.getOrientation()==LinearLayout.HORIZONTAL;
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(row?0:-1,-2,row?1:0);
        lp.setMargins(3,5,3,5);
        parent.addView(b,lp);
        return b;
    }

    private LinearLayout row() {
        LinearLayout line=new LinearLayout(host);
        center.addView(line,-1,-2);
        return line;
    }

    private void emptyNote() {
        TextView label = new TextView(host);
        label.setText(R.string.energy_empty_period);
        label.setTextSize(14);
        label.setTextColor(colors.text);
        label.setLineSpacing(4, 1.15f);
        label.setPadding(8, 16, 8, 12);
        center.addView(label);
    }

    private int dp(int n) { return ThemeViews.dp(center,n); }

    private TextView label(LinearLayout parent,String text,int size,int color,boolean bold) {
        TextView view=new TextView(host);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        if(bold) view.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        parent.addView(view,-1,-2);
        return view;
    }

    private void metric(LinearLayout row,String name,String value,String caption,boolean tag) {
        LinearLayout box=new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(11),dp(12),dp(11),dp(12));
        box.setBackground(ThemeViews.shape(box,(colors.button&0xffffff)|0x99000000,colors.border,16));
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(0,-1,1);
        size.setMargins(dp(3),dp(4),dp(3),dp(4));
        row.addView(box,size);
        label(box,name,14,colors.muted,false);
        TextView main=label(box,value,28,colors.text,true);
        int space=value.indexOf(' ');
        if(space>0 && !value.startsWith("R$")) {
            android.text.SpannableString span=new android.text.SpannableString(value);
            span.setSpan(new android.text.style.RelativeSizeSpan(.55f),space,value.length(),0);
            main.setText(span);
        }
        main.setGravity(Gravity.CENTER_VERTICAL);
        main.setSingleLine(true);
        main.setHorizontallyScrolling(false);
        main.setAutoSizeTextTypeUniformWithConfiguration(10,29,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        main.getLayoutParams().height=dp(56);
        TextView sub=label(box,caption,12,tag?colors.accent:colors.muted,false);
        if(tag) {
            sub.setBackground(ThemeViews.shape(sub,(colors.accent&0xffffff)|0x19000000,0,8));
            sub.setPadding(dp(6),dp(3),dp(6),dp(3));
            sub.getLayoutParams().width=-2;
        }
    }

    private void show(Energy.Metrics m,List<ContentValues> entries,DateFormat dates) {
        colors=new ThemeManager(host).resolve(host.getResources().getConfiguration().uiMode);
        center.removeAllViews();
        LinearLayout header=row();
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=label(header,"Energy Center",19,colors.text,true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0,dp(48),1));
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.trip_energy,0,0,0);
        title.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(colors.accent));
        title.setCompoundDrawablePadding(dp(5));
        title.setMaxLines(2);
        title.setAutoSizeTextTypeUniformWithConfiguration(10,19,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        LinearLayout periods=new LinearLayout(host);
        periods.setBackground(ThemeViews.shape(periods,0,colors.border,19));
        header.addView(periods,new LinearLayout.LayoutParams(0,dp(42),1.25f));
        String[] shortNames={"Hoje","7d","30d","Tudo"};
        for(int i=0;i<shortNames.length;i++) {
            int n=i;
            Button b=button(periods,shortNames[i],()->{period=n;refresh();});
            b.setContentDescription(Energy.PERIODS[i]);
            b.setPadding(0,0,0,0);
            b.setMinimumWidth(0);
            b.setMinHeight(0);
            b.setMaxLines(1);
            b.setAutoSizeTextTypeUniformWithConfiguration(9,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            b.setSelected(i==period);
            b.setBackground(ThemeViews.shape(b,i==period?colors.accent:0,0,18));
            b.setTextColor(i==period?colors.ink:colors.muted);
            b.getLayoutParams().height=-1;
        }
        LinearLayout top=row(),bottom=row();
        for(LinearLayout pair:new LinearLayout[]{top,bottom})
            ((LinearLayout.LayoutParams)pair.getLayoutParams()).weight=1;
        metric(top,"Consumo Elétrico",m.electric,"Estimativa · "+m.reference,true);
        metric(top,"Consumo Combustível",m.fuel,"Tanque cheio · "+m.reference,true);
        metric(bottom,"Gasto no Período",m.spend,m.split,false);
        metric(bottom,"Custo por "+units.length(),m.rate,m.distance,false);
        LinearLayout buttons=row();
        button(buttons,"+ Recarga",()->editor(null,false));
        button(buttons,"+ Abastecimento",()->editor(null,true));
        button(buttons,logs?"Fechar":"Registros",()->{logs=!logs;refresh();});
        for(int i=0;i<3;i++) {
            Button b=(Button)buttons.getChildAt(i);
            b.setPadding(0,0,0,0);
            b.setSingleLine(true);
            b.setHorizontallyScrolling(false);
            b.setAutoSizeTextTypeUniformWithConfiguration(9,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            b.getLayoutParams().height=dp(48);
        }
        if (logs && entries.isEmpty()) emptyNote();
        for(ContentValues item:entries) {
            boolean fuel="fuel".equals(item.getAsString("kind"));
            button(center,dates.format(new Date(item.getAsLong("recorded_at")))+" · "+item.getAsDouble("amount")
                    +(fuel?" L":" kWh")+" · "+Energy.money(item.getAsLong("total_cost_cents")),()->editor(item,fuel));
        }
    }

    private EditText field(LinearLayout form,String name,String value) {
        EditText edit=new EditText(host);
        edit.setHint(name);
        edit.setSingleLine();
        edit.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        edit.setText(value);
        edit.setContentDescription(name);
        form.addView(edit);
        return edit;
    }

    static String price(Long value,int places) {
        return value==null?"":BigDecimal.valueOf(value,places).toPlainString();
    }

    static BigDecimal number(EditText e) {
        String s=e.getText().toString().trim().replace(',','.');
        if(s.isEmpty()) return null;
        BigDecimal n=new BigDecimal(s);
        if(n.signum()<0 || n.doubleValue()>10000000 || n.scale()>6) throw new IllegalArgumentException();
        return n;
    }

    void tariff(boolean fuel) {
        String key=fuel?"gasPrice":"chargePrice";
        LinearLayout form=new LinearLayout(host);
        EditText value=field(form,"Preço",prefs.contains(key)?price(prefs.getLong(key,0),6):"");
        new AlertDialog.Builder(host).setTitle(fuel?"R$/litro":"R$/kWh").setView(form)
                .setNegativeButton("Cancelar",null).setPositiveButton("Salvar",(d,w)->{
                    try {
                        BigDecimal n=number(value);
                        if(n==null) prefs.edit().remove(key).apply();
                        else prefs.edit().putLong(key,n.movePointRight(6).longValueExact()).apply();
                        host.refreshSection();
                    } catch(RuntimeException bad) { Toast.makeText(host,"Tarifa inválida",Toast.LENGTH_SHORT).show(); }
                }).show();
    }

    private void editor(ContentValues old,boolean fuel) {
        boolean fresh=old==null;
        ContentValues values=fresh?new ContentValues():new ContentValues(old);
        long id=fresh?-1:old.getAsLong("id");
        values.remove("id");
        String key=fuel?"gasPrice":"chargePrice";
        if(fresh) {
            values.put("created_at",System.currentTimeMillis());
            values.put("recorded_at",System.currentTimeMillis());
            if(prefs.contains(key)) values.put("unit_price_micros",prefs.getLong(key,0));
        }
        ScrollView scroll=new ScrollView(host);
        LinearLayout form=new LinearLayout(host);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(32,12,32,12);
        scroll.addView(form);
        SimpleDateFormat date=new SimpleDateFormat("dd/MM/yyyy HH:mm",Locale.ROOT);
        date.setLenient(false);
        EditText when=field(form,"dd/MM/aaaa HH:mm",null);
        when.setInputType(InputType.TYPE_CLASS_DATETIME);
        when.setText(date.format(new Date(values.getAsLong("recorded_at"))));
        EditText amount=field(form,fuel?"Litros":"Energia (kWh)",values.getAsString("amount"));
        EditText unit=field(form,fuel?"R$/litro":"R$/kWh",price(values.getAsLong("unit_price_micros"),6));
        EditText total=field(form,"Total R$ (vazio calcula pela tarifa)",price(values.getAsLong("total_cost_cents"),2));
        EditText odo=field(form,"Odômetro ("+units.length()+")",values.getAsString("odometer_km")==null ? "" :
                UnitManager.decimal(units.distance(values.getAsDouble("odometer_km"))));
        CheckBox full=new CheckBox(host);
        full.setText(R.string.energy_full_tank);
        full.setChecked(!fresh && values.getAsInteger("full_tank")==1);
        if(fuel) form.addView(full);
        EditText initial=field(form,"Carga inicial (%)",values.getAsString("start_soc"));
        EditText end=field(form,"Carga final (%)",values.getAsString("end_soc"));
        if(fuel) { initial.setVisibility(View.GONE); end.setVisibility(View.GONE); }
        EditText note=field(form,"Observações",null);
        note.setInputType(InputType.TYPE_CLASS_TEXT);
        note.setText(values.getAsString("note"));
        AlertDialog.Builder builder=new AlertDialog.Builder(host).setTitle(fuel?"Abastecimento":"Recarga")
                .setView(scroll).setPositiveButton("Salvar",null).setNegativeButton("Cancelar",null);
        if(!fresh) builder.setNeutralButton("Excluir",(d,w)->confirm("Excluir este registro?",()->write(db->Energy.save(db,id,null))));
        AlertDialog dialog=builder.show();
        dialog.getButton(-1).setOnClickListener(v->{
            try {
                String stamp=when.getText().toString();
                Date parsed=date.parse(stamp);
                if(parsed==null) throw new IllegalArgumentException();
                long time=parsed.getTime();
                if(!date.format(new Date(time)).equals(stamp) || time>System.currentTimeMillis()) throw new IllegalArgumentException();
                BigDecimal qty=number(amount), rate=number(unit), cost=number(total), distance=number(odo);
                if(qty==null || qty.signum()<=0) throw new IllegalArgumentException();
                Long micros=rate==null?null:rate.movePointRight(6).longValueExact();
                Long cents=cost==null?null:cost.movePointRight(2).longValueExact();
                if(cents==null && micros!=null) cents=Energy.cents(qty,micros);
                values.put("kind",fuel?"fuel":"charge");
                values.put("recorded_at",time);
                values.put("amount",qty.doubleValue());
                values.put("unit_price_micros",micros);
                values.put("total_cost_cents",cents);
                values.put("odometer_km",distance==null?null:units.km(distance.doubleValue()));
                values.put("full_tank",full.isChecked()?1:0);
                for(EditText e:new EditText[]{initial,end}) {
                    BigDecimal n=number(e);
                    if(n!=null && n.intValueExact()>100) throw new IllegalArgumentException();
                    values.put(e==initial?"start_soc":"end_soc",n==null?null:n.intValueExact());
                }
                values.put("note",note.getText().toString());
                write(db->Energy.save(db,id,values));
                dialog.dismiss();
            } catch(Exception bad) {
                Toast.makeText(host,"Confira quantidade, data, valores e percentuais.",Toast.LENGTH_LONG).show();
            }
        });
    }
}
