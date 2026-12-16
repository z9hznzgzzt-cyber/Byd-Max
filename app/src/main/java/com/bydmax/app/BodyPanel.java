package com.bydmax.app;

import android.app.*;
import android.widget.*;
import java.util.concurrent.*;
import static com.bydmax.app.VehicleCapabilities.*;

final class BodyPanel {
    private static final ExecutorService worker=Executors.newSingleThreadExecutor();
    private static final java.util.concurrent.atomic.AtomicBoolean busy=new java.util.concurrent.atomic.AtomicBoolean();
    private static final VehicleCommandController controller=VehicleCommandController.shared;

    static java.util.List<BydCommandPort.BodyCommand> visibleCommands(
            java.util.List<BydCommandPort.BodyCommand> commands,boolean probe){
        java.util.List<BydCommandPort.BodyCommand> out=new java.util.ArrayList<>();
        for(BydCommandPort.BodyCommand cmd:commands){
            if(!probe && cmd.hiddenInControls())continue;
            out.add(cmd);
        }
        return out;
    }

    static void open(Activity a,boolean probe) {
        if(ValetManager.shared(a).isActive()){
            ValetUi.requireUnlock(a,ValetManager.shared(a),()->openUnlocked(a,probe));
            return;
        }
        openUnlocked(a,probe);
    }

    private static void openUnlocked(Activity a,boolean probe) {
        long epoch=controller.epoch();
        if(controller.demo){toast(a,"Simular · bloqueado");return;}
        worker.execute(()->{
            BydVehicleRepository repo=new BydVehicleRepository(a.getApplicationContext());
            VehicleCapabilities caps=detect(a,repo);
            caps.discover(repo);
            java.util.List<BydCommandPort.BodyCommand> visible=visibleCommands(caps.commands,probe);
            StringBuilder extra=new StringBuilder();
            show(extra,"Aquecimento passageiro",caps.optional("PASSENGER_SEAT_HEATING",SEATS,"getSeatHeatingState",2));
            show(extra,"Aquecimento",caps.optional("DRIVER_SEAT_HEATING",SEATS,"getSeatHeatingState",1));
            show(extra,"Ventilação",caps.optional("SEAT_VENTILATION",SEATS,"getSeatVentilatingState",1));
            show(extra,"Passageiro",caps.optional("PASSENGER_SEAT_VENTILATION",SEATS,"getSeatVentilatingState",2));
            show(extra,"Luz ambiente",caps.optional("ATMOSPHERE_LIGHT",SET,"getAtmosphereLight"));
            show(extra,"Multicolor",caps.optional("MULTICOLOR_LIGHT",SET,"getMulticolorLight"));
            a.runOnUiThread(()->{
                if(a.isDestroyed() || a.isFinishing() || epoch!=controller.epoch())return;
                String[] labels=new String[visible.size()];
                for(int i=0;i<labels.length;i++){
                    BydCommandPort.BodyCommand cmd=visible.get(i);
                    labels[i]=cmd.label+(cmd.preview.isEmpty()?"":" · "+cmd.preview);
                }
                new AlertDialog.Builder(a).setTitle((probe?"Sonda":"Carroceria e energia")+
                        " · P + 0 km/h"+extra+(labels.length==0?"\nSem comandos disponíveis":""))
                        .setItems(labels,(d,i)->prompt(a,visible.get(i),epoch,probe))
                        .setNegativeButton("Fechar",null).show();
            });
        });
    }

    private static void show(StringBuilder s,String label,Number n){
        if(n!=null)s.append("\n").append(label).append(" · ").append(n);
    }

    enum WindowAction {
        OPEN("Abrir",1), HALF("Meio",4), CLOSE("Fechar",2), STOP("Parar",3);
        final String label;
        final int value;
        WindowAction(String label,int value){this.label=label;this.value=value;}
    }

    // setPadRotation (1=Horizontal, 2=Vertical) é invertido em relação à telemetria
    // setting.push.1106247692 (1=Vertical, 2=Horizontal, 0=Parado).
    enum RotationAction {
        HORIZONTAL("Horizontal",1), VERTICAL("Vertical",2);
        final String label;
        final int value;
        RotationAction(String label,int value){this.label=label;this.value=value;}
    }

    enum EnergyFeedbackAction {
        STANDARD("Padrão",2), HIGH("Alta",3);
        final String label;
        final int value;
        EnergyFeedbackAction(String label,int value){this.label=label;this.value=value;}
    }

    private static void prompt(Activity a,BydCommandPort.BodyCommand cmd,long epoch,boolean probe){
        if(!probe && (cmd.window() || cmd.rotation() || cmd.energyFeedback())){
            LinearLayout buttons=new LinearLayout(a);
            TextView state=new TextView(a);
            state.setText(cmd.preview);
            LinearLayout content=new LinearLayout(a);
            content.setOrientation(LinearLayout.VERTICAL);
            content.addView(state);
            content.addView(buttons);
            if(cmd.window()){
                for(WindowAction action:WindowAction.values()){
                    addActionButton(a,buttons,cmd,epoch,state,action.label,action.value);
                }
            } else if(cmd.rotation()){
                for(RotationAction action:RotationAction.values()){
                    addActionButton(a,buttons,cmd,epoch,state,action.label,action.value);
                }
            } else {
                for(EnergyFeedbackAction action:EnergyFeedbackAction.values()){
                    addActionButton(a,buttons,cmd,epoch,state,action.label,action.value);
                }
            }
            new AlertDialog.Builder(a).setTitle(cmd.label+" · P + 0 km/h")
                    .setMessage("Mantenha a área livre. Cada toque envia um comando.")
                    .setView(content).setNegativeButton("Voltar",null).show();
            return;
        }
        EditText input=new EditText(a);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setHint(cmd.min+" a "+cmd.max);
        AlertDialog.Builder dialog=new AlertDialog.Builder(a).setTitle(cmd.label+" · P + 0 km/h")
                .setMessage("Mapeamento em teste. Mantenha a área livre. Uma chamada real."+
                        (cmd.constants.isEmpty()?"":"\n"+cmd.constants))
                .setNegativeButton("Cancelar",null);
        if(cmd.max>0 && !probe && !cmd.constants.isEmpty()){
            String[] choices=cmd.constants.keySet().toArray(new String[0]);
            dialog.setSingleChoiceItems(choices,-1,(d,i)->input.setText(String.valueOf(cmd.constants.get(choices[i]))));
        } else if(cmd.max>0)dialog.setView(input);
        dialog.setPositiveButton("Enviar uma vez",(d,i)->{
            int value;
            try {value=cmd.max==0?0:Integer.parseInt(input.getText().toString());}
            catch(NumberFormatException e){toast(a,"Informe um inteiro");return;}
            if(!cmd.constants.isEmpty() && !cmd.constants.containsValue(value)){
                toast(a,"Use uma constante listada");return;
            }
            send(a,cmd,epoch,probe,value,null);
        }).show();
    }

    private static void addActionButton(Activity a,LinearLayout buttons,BydCommandPort.BodyCommand cmd,
                                        long epoch,TextView state,String label,int value){
        Button button=new Button(a);
        button.setText(label);
        button.setOnClickListener(v->send(a,cmd,epoch,false,value,state));
        buttons.addView(button,new LinearLayout.LayoutParams(0,-2,1));
    }

    private static void send(Activity a,BydCommandPort.BodyCommand cmd,long epoch,boolean probe,
                             int value,TextView state){
        if(!busy.compareAndSet(false,true)){toast(a,"Aguarde a releitura");return;}
        java.util.concurrent.atomic.AtomicBoolean foreground=new java.util.concurrent.atomic.AtomicBoolean(true);
        Application.ActivityLifecycleCallbacks lifecycle=new Application.ActivityLifecycleCallbacks(){
            public void onActivityPaused(@androidx.annotation.NonNull Activity activity){
                if(activity==a)foreground.set(false);
            }
            public void onActivityStarted(@androidx.annotation.NonNull Activity activity){}
            public void onActivityStopped(@androidx.annotation.NonNull Activity activity){}
            public void onActivityResumed(@androidx.annotation.NonNull Activity activity){}
            public void onActivityDestroyed(@androidx.annotation.NonNull Activity activity){}
            public void onActivityCreated(@androidx.annotation.NonNull Activity activity,android.os.Bundle state){}
            public void onActivitySaveInstanceState(@androidx.annotation.NonNull Activity activity,@androidx.annotation.NonNull android.os.Bundle state){}
        };
        a.getApplication().registerActivityLifecycleCallbacks(lifecycle);
        long issued=android.os.SystemClock.elapsedRealtime();
        worker.execute(()->{
            String result;
            try {result=controller.bodywork(cmd,value,true,epoch,()->foreground.get() && !a.isFinishing() && !a.isDestroyed() && !a.isChangingConfigurations() &&
                    android.os.SystemClock.elapsedRealtime()-issued<=1000);}
            catch(Exception | LinkageError e){result="Erro "+e;}
            finally {
                a.getApplication().unregisterActivityLifecycleCallbacks(lifecycle);
                busy.set(false);
            }
            EngineeringDigest.record((probe?"Sonda ":"Controle ")+cmd.label+" "+value+" "+result);
            if(state!=null){
                String feedback=result;
                a.runOnUiThread(()->state.setText(feedback));
            }else toast(a,result);
        });
    }

    static void toast(Activity a,String text){
        a.runOnUiThread(()->Toast.makeText(a,text,Toast.LENGTH_LONG).show());
    }
}
