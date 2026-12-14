package com.bydmax.app;

import android.app.AlertDialog;
import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.net.*;
import android.view.View;
import android.widget.*;
import java.util.*;

@android.annotation.SuppressLint("ViewConstructor")
final class RouteView extends View {
    static class Point {
        final double lat,lng;
        final int segment;
        Point(double lat,double lng,int segment) { this.lat=lat; this.lng=lng; this.segment=segment; }
    }
    static List<Point> read(Context app,long id) {
        List<Point> points=new ArrayList<>();
        try(BydMaxDatabase db=new BydMaxDatabase(app);
            Cursor c=db.getReadableDatabase().rawQuery("SELECT lat,lng,segment FROM trip_points WHERE trip_id=? ORDER BY elapsed_ms,id",
                    new String[]{""+id})) {
            while(c.moveToNext()) points.add(new Point(c.getDouble(0),c.getDouble(1),c.getInt(2)));
        }
        return points;
    }

    final Path path=new Path();
    final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    final int accent;
    float x1,y1,x2,y2;

    RouteView(Context context,List<Point> points,ThemeManager.Palette p) {
        super(context);
        setBackgroundColor(p.button);
        accent=p.accent;
        double minX=Double.MAX_VALUE,minY=Double.MAX_VALUE,maxX=-Double.MAX_VALUE,maxY=-Double.MAX_VALUE;
        double cos=Math.cos(Math.toRadians(points.get(0).lat));
        for(Point v:points) {
            minX=Math.min(v.lng*cos,minX); maxX=Math.max(v.lng*cos,maxX);
            minY=Math.min(v.lat,minY); maxY=Math.max(v.lat,maxY);
        }
        int segment=-1;
        double span=Math.max(1e-8,Math.max(maxX-minX,maxY-minY));
        for(int i=0;i<points.size();i++) {
            Point v=points.get(i);
            x2=(float)((v.lng*cos-(maxX+minX)/2)/span);
            y2=(float)(((maxY+minY)/2-v.lat)/span);
            if(i==0) {x1=x2;y1=y2;}
            if(i==0 || segment!=v.segment) path.moveTo(x2,y2);
            else path.lineTo(x2,y2);
            segment=v.segment;
        }
        setContentDescription("Traçado local. Início em verde e fim em vermelho.");
    }

    @Override protected void onDraw(@androidx.annotation.NonNull Canvas canvas) {
        float scale=Math.min(getWidth(),getHeight())*.84f;
        if(scale<=0) return;
        canvas.translate(getWidth()/2f,getHeight()/2f);
        canvas.scale(scale,scale);
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeJoin(Paint.Join.ROUND);
        pen.setStrokeWidth(ThemeViews.dp(this,3)/scale);
        pen.setColor(accent);
        canvas.drawPath(path,pen);
        pen.setStyle(Paint.Style.FILL);
        pen.setColor(0xff26b779);
        canvas.drawCircle(x1,y1,.032f,pen);
        pen.setColor(0xffef5350);
        canvas.drawCircle(x2,y2,.022f,pen);
    }

    static boolean online(Context c) {
        if (!Travel.prefs(c).getBoolean("online",false)) return false;
        try {
            ConnectivityManager cm=c.getSystemService(ConnectivityManager.class);
            NetworkCapabilities caps=cm.getNetworkCapabilities(cm.getActiveNetwork());
            return caps!=null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch(RuntimeException blocked) { return false; }
    }

    static void open(MainActivity owner,Journal journal,long id,String title,String summary) {
        long version=Travel.epoch.get();
        BydMaxDatabase.IO.execute(()->{
            try {
                List<Point> points=read(owner,id);
                owner.runOnUiThread(()->{
                    if(owner.isDestroyed() || owner.isFinishing() || version!=Travel.epoch.get()) return;
                    ThemeManager.Palette p=new ThemeManager(owner).resolve(owner.getResources().getConfiguration().uiMode);
                    AlertDialog.Builder dialog=new AlertDialog.Builder(owner,p.light ?
                            android.R.style.Theme_Material_Light_Dialog_Alert : android.R.style.Theme_Material_Dialog_Alert)
                            .setTitle(title).setMessage(summary).setNegativeButton("Voltar",null);
                    if(points.isEmpty()) { dialog.show(); return; }
                    LinearLayout body=new LinearLayout(owner);
                    body.setOrientation(LinearLayout.VERTICAL);
                    body.addView(new RouteView(owner,points,p),-1,Math.min(ThemeViews.dp(body,320),
                            owner.getResources().getDisplayMetrics().heightPixels/2));
                    dialog.setView(body).setNeutralButton("Apagar trajeto",(d,w)->journal.erase(id));
                    if(online(owner)) {
                        Button map=new Button(owner);
                        map.setText(R.string.route_open_online_map);
                        map.setOnClickListener(v->{
                            try {
                                if(online(owner)) owner.startActivity(new Intent(owner,RouteMapActivity.class)
                                    .putExtra("trip",id).putExtra("color",p.accent).putExtra("light",p.light));
                                else Toast.makeText(owner,"Mapa offline · traçado local",Toast.LENGTH_SHORT).show();
                            } catch(RuntimeException blocked) {
                                Toast.makeText(owner,"Mapa indisponível nesta central",Toast.LENGTH_SHORT).show();
                            }
                        });
                        body.addView(map);
                    }
                    dialog.show();
                });
            } catch(RuntimeException error) { journal.failed(); }
        });
    }
}
