package com.bydmax.app;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;
import com.bydmax.app.VehicleCapabilities.Operation;
import static com.bydmax.app.VehicleCapabilities.Operation.*;

@android.annotation.SuppressLint("ViewConstructor")
final class ClimateScreen extends LinearLayout {
    private final VehicleCommandController c;
    private final ThemeManager.Palette p;
    private final UnitManager units;
    private final ArrayList<Runnable> bindings=new ArrayList<>();
    private final CabinView cabin;
    private final boolean wide;
    private static final int HOT=0xffec5648, COLD=0xff218af2;

    ClimateScreen(Context context,ThemeManager.Palette palette,VehicleCommandController commands,Runnable back) {
        super(context);
        c=commands;
        p=palette;
        units=new UnitManager(context);
        wide=getResources().getConfiguration().orientation==2;
        setOrientation(VERTICAL);
        setBackground(ThemeViews.shape(this,p.surface,p.border,20));
        int pad=dp(6);
        setPadding(pad,pad,pad,pad);
        LinearLayout header=row();
        addView(header,-1,dp(48));
        Button close=button("‹ Controles",back);
        header.addView(close,dp(92),-1);
        TextView title=text("Climatização",20);
        header.addView(title,new LayoutParams(0,-1,1));
        if(!c.demo)bindings.add(()->{
            VehicleSnapshot current=c.current;
            Double external=current==null?null:current.value(VehicleSignalCatalog.OUTSIDE);
            title.setText(external==null?"Climatização":"Clima · "+units.temperature(external));
        });
        TextView mode=text(c.demo?"Simulação":"A/C real",12);
        mode.setTextColor(p.accent);
        header.addView(mode,dp(c.demo?104:160),-1);
        if(!c.demo)bindings.add(()->mode.setText(c.message.isEmpty()?"A/C real":c.message));

        if(!c.demo){
            TextView air=text("",14);
            addView(air,-1,-2);
            bindings.add(()->{
                VehicleSnapshot v=c.current;
                if(v!=null)air.setText(v.summary(VehicleSignalCatalog.PM_IN,VehicleSignalCatalog.PM_OUT,
                        VehicleSignalCatalog.ECO,VehicleSignalCatalog.AUTO_CLEAN,VehicleSignalCatalog.PAUSE,VehicleSignalCatalog.REMOTE));
            });
        }
        FrameLayout scene=new FrameLayout(context);
        addView(scene,new LayoutParams(-1,0,1));
        cabin=new CabinView(context,p.light,c);
        scene.addView(cabin,-1,-1);
        for(boolean left:new boolean[]{true,false}) {
            LinearLayout zone=row();
            zone.setBackground(ThemeViews.shape(this,(p.surface&0xffffff)|0xe6000000,p.border,18));
            FrameLayout.LayoutParams params=new FrameLayout.LayoutParams(-2,-1,left?Gravity.START:Gravity.END);
            params.setMargins(0,dp(5),0,dp(5));
            scene.addView(zone,params);
            Operation op=left?DRIVER:PASSENGER;
            LinearLayout temp=temperature(op,left?"Motorista":"Passageiro");
            Strip seat=new Strip(left?HEAT_LEFT:HEAT_RIGHT);
            boolean supported=c.visible(seat.op)||c.visible(left?COOL_LEFT:COOL_RIGHT);
            seat.setVisibility(supported?VISIBLE:GONE);
            temp.setVisibility(c.visible(op)?VISIBLE:GONE);
            int width=dp(wide?76:62);
            if(left) zone.addView(temp,width,-1);
            zone.addView(seat,dp(wide?40:32),-1);
            if(!left) zone.addView(temp,width,-1);
            if(!supported && !c.visible(op)) zone.setVisibility(GONE);
        }
        if(!wide && getResources().getConfiguration().screenHeightDp>=800) {
            TextView airflow=text("",16);
            airflow.setTextColor(p.muted);
            FrameLayout.LayoutParams info=new FrameLayout.LayoutParams(-1,dp(40),Gravity.TOP);
            info.setMargins(dp(96),dp(34),dp(96),0);
            scene.addView(airflow,info);
            bindings.add(()->airflow.setText(!c.known(FAN)?"Ventilação · —":c.get(FAN)==8?"Ventilação · AUTO":
                    !c.on(FAN)?"Ventilação · OFF":"Ventilação · "+c.get(FAN)+" / 7"));
        }
        LinearLayout console=new LinearLayout(context);
        console.setOrientation(wide?HORIZONTAL:VERTICAL);
        console.setGravity(Gravity.CENTER);
        console.setBackground(ThemeViews.shape(this,p.button,p.border,18));
        addView(console,-1,-2);
        LinearLayout power=row(),fan=row(),flow=row();
        group(console,power,5,52);
        group(console,fan,3.8f,60);
        group(console,flow,7,52);
        fan.setPadding(dp(4),0,dp(4),0);
        if(c.visible(FAN)) {
            if(c.demo)action(power,FAN,"OFF",0);
            ImageView icon=new ImageView(context);
            icon.setImageResource(R.drawable.dock_fan);
            icon.setColorFilter(p.accent);
            fan.addView(icon,dp(28),dp(28));
            fan.addView(new Strip(FAN),new LayoutParams(0,-1,1));
        } else fan.setVisibility(GONE);
        action(power,COMPRESSOR,"A/C",-1);
        action(power,FAN,"AUTO",8);
        if(!c.demo)action(power,AC_POWER,"Ligar/Desl.",-1);
        action(power,SYNC,"SYNC",-1);
        action(power,MAX_AC,"MAX A/C",-1);
        action(flow,FACE,"Rosto",-1);
        action(flow,FEET,"Pés",-1);
        action(flow,GLASS,"Para-brisa",-1);
        action(flow,FRONT,"Frontal", -1);
        action(flow,REAR,"Traseiro",-1);
        action(flow,RECIRCULATE,"Ar interno",-1);
        if(c.demo)action(flow,PURIFY,"PM2.5",-1);
    }

    void refresh() {
        for(Runnable bind:bindings) bind.run();
        cabin.invalidate();
    }
    private void group(LinearLayout parent,LinearLayout group,float weight,int height) {
        parent.addView(group,new LayoutParams(wide?0:-1,dp(height),wide?weight:0));
    }
    private int dp(int n) { return ThemeViews.dp(this,n); }
    private LinearLayout row() {
        LinearLayout row=new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER);
        row.setBaselineAligned(false);
        return row;
    }
    private TextView text(String name,int size) {
        TextView v=new TextView(getContext());
        v.setText(name);
        v.setGravity(Gravity.CENTER);
        v.setTextColor(p.text);
        v.setMaxLines(1);
        v.setAutoSizeTextTypeUniformWithConfiguration(9,size,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        return v;
    }
    private Button button(String name,Runnable click) {
        Button b=new Button(getContext());
        b.setText(name);
        b.setAllCaps(false);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setPadding(0,0,0,0);
        b.setMaxLines(2);
        b.setAutoSizeTextTypeUniformWithConfiguration(9,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        ThemeViews.button(b,p);
        b.setOnClickListener(v->click.run());
        return b;
    }
    private void send(Operation op,int value) {
        if(c.command(op,value)==CommandResult.BLOCKED)
            Toast.makeText(getContext(),c.message,Toast.LENGTH_SHORT).show();
    }
    private void action(LinearLayout parent,Operation op,String label,int target) {
        if(!c.visible(op)) return;
        Button b=button(label,()->send(op,target<0?(c.on(op)?0:1):target));
        if(!c.demo && op==FAN && target==8)b.setEnabled(false);
        if(op==MAX_AC || op==GLASS) {
            b.setText(op==MAX_AC?"MAX\nA/C":"Para-\nbrisa");
            b.setContentDescription(label);
        }
        if(op==FRONT||op==REAR||op==RECIRCULATE) {
            b.setContentDescription(label);
            b.setText("");
            b.setGravity(Gravity.CENTER);
            b.setPadding(0,dp(12),0,dp(12));
            b.setCompoundDrawablesWithIntrinsicBounds(0,op==FRONT?R.drawable.dock_defrost:
                    op==REAR?R.drawable.dock_rear:R.drawable.dock_air,0,0);
        }
        LayoutParams size=new LayoutParams(0,dp(48),1);
        size.setMargins(dp(1),0,dp(1),0);
        parent.addView(b,size);
        bindings.add(()->{
            b.setSelected(c.known(op) && (target<0?c.on(op):c.get(op)==target));
            b.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(b.isSelected()?p.ink:p.text));
        });
    }
    private LinearLayout temperature(Operation op,String name) {
        LinearLayout zone=new LinearLayout(getContext());
        zone.setOrientation(VERTICAL);
        TextView value=text("—",27);
        value.setTypeface(Typeface.DEFAULT_BOLD);
        zone.addView(value,-1,dp(36));
        zone.addView(text(name,12),-1,dp(20));
        bindings.add(()->value.setText(!c.known(op)?"—":units.fahrenheit()?units.temperature(c.get(op)):c.get(op)+"°"));
        for(int step:new int[]{1,-1}) {
            Button b=button(step>0?"+":"−",()->send(op,Math.max(c.min,Math.min(c.max,c.get(op)+step))));
            b.setContentDescription((step>0?"Aumentar ":"Diminuir ")+name);
            b.setBackgroundColor(Color.TRANSPARENT);
            b.setTextColor(step>0?HOT:COLD);
            b.setAutoSizeTextTypeUniformWithConfiguration(14,26,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            zone.addView(b,-1,dp(40));
            if(step>0) zone.addView(new Strip(op),new LayoutParams(-1,0,1));
        }
        return zone;
    }

    private final class Strip extends View {
        final Operation op;
        final boolean thermal,left;
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        final android.graphics.drawable.Drawable seat,filledSeat;
        int previous=Integer.MIN_VALUE;
        Strip(Operation operation) {
            super(ClimateScreen.this.getContext());
            op=operation;
            thermal=op==HEAT_LEFT||op==HEAT_RIGHT;
            left=op==HEAT_LEFT||op==DRIVER;
            seat=thermal?java.util.Objects.requireNonNull(getContext().getDrawable(R.drawable.seat_thermal)).mutate():null;
            filledSeat=thermal?java.util.Objects.requireNonNull(getContext().getDrawable(R.drawable.seat_active)).mutate():null;
            setClickable(true);
            bindings.add(()->{
                setContentDescription((op==FAN?"Ventilação":(thermal?"Banco ":"Temperatura ")+(left?"motorista":"passageiro"))
                        +" · "+(thermal?c.seat(left):c.known(op)?c.get(op):"—"));
                invalidate();
            });
        }
        int heat() { return c.visible(op)?3:0; }
        int cool() { return c.visible(left?COOL_LEFT:COOL_RIGHT)?3:0; }

        @Override protected void onDraw(@androidx.annotation.NonNull Canvas canvas) {
            float w=getWidth(),h=getHeight();
            if(op==FAN) {
                float step=w/7;
                for(int i=0;i<7;i++) {
                    paint.setColor(c.airflowLevel()>i && c.airflowLevel()<=7?p.accent:p.border);
                    canvas.drawRoundRect(step*(i+.16f),h*(.69f-i*.095f),step*(i+.84f),h*.88f,dp(4),dp(4),paint);
                }
            } else if(thermal) {
                int n=heat()+1+cool(),value=c.seat(left);
                float step=h/n;
                for(int i=0;i<n;i++) {
                    int level=heat()-i;
                    if(level==0) {
                        int side=(int)Math.min(w*.82f,step*.85f);
                        int x=(int)(w-side)/2,y=(int)(step*(i+.5f)-side/2f);
                        android.graphics.drawable.Drawable symbol=value==0?seat:filledSeat;
                        symbol.setBounds(x,y,x+side,y+side);
                        symbol.setTint(value>0?HOT:value<0?COLD:p.muted);
                        symbol.draw(canvas);
                    } else {
                        int tint=level>0?HOT:COLD;
                        paint.setColor(tint);
                        paint.setAlpha(level*value>0 && Math.abs(level)<=Math.abs(value)?255:56);
                        canvas.drawRoundRect(.24f*w,(i+.21f)*step,.76f*w,(i+.79f)*step,dp(6),dp(6),paint);
                    }
                }
            } else {
                int n=c.divisions();
                float step=h/n;
                for(int i=0;i<n;i++) {
                    boolean selected=c.known(op) && c.max-i==c.get(op);
                    paint.setColor(androidx.core.graphics.ColorUtils.blendARGB(HOT,COLD,(float)i/(n-1)));
                    paint.setAlpha(selected?255:155);
                    float side=selected?.14f*w:.29f*w;
                    canvas.drawRoundRect(side,step*(i+.10f),w-side,step*(i+.90f),dp(4),dp(4),paint);
                }
            }
        }

        @Override public boolean performClick() { super.performClick(); return true; }
        @Override public boolean onTouchEvent(android.view.MotionEvent e) {
            int action=e.getActionMasked();
            if(action==android.view.MotionEvent.ACTION_DOWN) {
                previous=Integer.MIN_VALUE;
                getParent().requestDisallowInterceptTouchEvent(true);
            }
            if(action==android.view.MotionEvent.ACTION_CANCEL) return true;
            if(action==android.view.MotionEvent.ACTION_UP) {
                performClick();
                if(c.demo)return true;
            }
            if(!c.demo && action!=android.view.MotionEvent.ACTION_UP)return true;
            if(c.demo && action!=android.view.MotionEvent.ACTION_MOVE && action!=android.view.MotionEvent.ACTION_DOWN)return true;
            float y=Math.max(0,Math.min(.99999f,e.getY()/Math.max(1,getHeight())));
            int next=op==FAN?Math.max(1,Math.min(7,1+(int)(7*e.getX()/Math.max(1,getWidth())))):
                    thermal?heat()-(int)(y*(heat()+1+cool())):c.temperature(y);
            if(next==previous || (!c.demo && previous!=Integer.MIN_VALUE)) return true;
            previous=next;
            if(!thermal) send(op,next);
            else {
                Operation cold=left?COOL_LEFT:COOL_RIGHT;
                send(next<0 || next==0 && (c.seat(left)<0||heat()==0)?cold:op,Math.abs(next));
            }
            return true;
        }
    }
}
