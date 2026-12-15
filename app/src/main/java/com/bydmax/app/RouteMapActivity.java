package com.bydmax.app;

import android.app.Activity;
import android.os.*;
import android.widget.*;
import org.maplibre.android.MapLibre;
import org.maplibre.android.annotations.*;
import org.maplibre.android.maps.*;
import org.maplibre.android.geometry.*;
import org.maplibre.android.camera.CameraUpdateFactory;
import java.util.*;

// O processo principal mantém a viagem em Canvas sob esta janela.
public final class RouteMapActivity extends Activity {
    private MapView map;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable timeout=this::fallback;

    private void fallback() {
        if(isFinishing() || isDestroyed()) return;
        Toast.makeText(this,"Mapa indisponível. Voltando ao traçado local.",Toast.LENGTH_SHORT).show();
        finish();
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        try {
            if(getSystemService(android.app.ActivityManager.class).getDeviceConfigurationInfo().reqGlEsVersion<0x30000) {
                fallback(); return;
            }
            MapLibre.getInstance(this);
            LinearLayout root=new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);
            Button back=new Button(this);
            back.setText(R.string.route_back_local);
            back.setOnClickListener(v->finish());
            root.addView(back);
            map=new MapView(this,MapLibreMapOptions.createFromAttributes(this).textureMode(true));
            root.addView(map,new LinearLayout.LayoutParams(-1,0,1));
            TextView credits=new TextView(this);
            credits.setText(android.text.Html.fromHtml("<a href='https://openfreemap.org/'>OpenFreeMap</a> · "
                    +"<a href='https://openmaptiles.org/'>OpenMapTiles</a> · "
                    +"<a href='https://www.openstreetmap.org/copyright'>© OpenStreetMap contributors</a>",0));
            credits.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
            root.addView(credits);
            setContentView(root);
            map.onCreate(state);
            handler.postDelayed(timeout,12000);
            map.addOnDidFailLoadingMapListener(reason->fallback());
            BydMaxDatabase.IO.execute(()->{
                try {
                    List<RouteView.Point> points=RouteView.read(this,getIntent().getLongExtra("trip",-1));
                    runOnUiThread(()->load(points));
                } catch(RuntimeException e) { runOnUiThread(this::fallback); }
            });
        } catch(RuntimeException | LinkageError e) { fallback(); }
    }

    private void load(List<RouteView.Point> points) {
        if(isDestroyed() || isFinishing() || points.isEmpty()) { fallback(); return; }
        try {
            String style=getIntent().getBooleanExtra("light",true)?"positron":"dark";
            map.getMapAsync(m->m.setStyle("https://tiles.openfreemap.org/styles/"+style,loaded->{
                if(isFinishing() || isDestroyed()) return;
                try {
                    LatLngBounds.Builder bounds=new LatLngBounds.Builder();
                    LatLng first=null,last=null;
                    int segment=-1;
                    List<LatLng> line=new ArrayList<>();
                    for(RouteView.Point p:points) {
                        if(segment!=p.segment) { draw(m,line); line=new ArrayList<>(); }
                        segment=p.segment;
                        last=new LatLng(p.lat,p.lng);
                        if(first==null) first=last;
                        line.add(last);
                        bounds.include(last);
                    }
                    draw(m,line);
                    if(first==null) { fallback(); return; }
                    m.addMarker(new MarkerOptions().position(first).title("Início"));
                    m.addMarker(new MarkerOptions().position(last).title("Fim"));
                    m.moveCamera(points.size()==1 ? CameraUpdateFactory.newLatLngZoom(first,15) :
                            CameraUpdateFactory.newLatLngBounds(bounds.build(),64));
                    handler.removeCallbacks(timeout);
                } catch(RuntimeException | LinkageError e) { fallback(); }
            }));
        } catch(RuntimeException | LinkageError e) { fallback(); }
    }

    private void draw(MapLibreMap map,List<LatLng> line) {
        if(line.size()>1) map.addPolyline(new PolylineOptions().addAll(line)
                .color(getIntent().getIntExtra("color",0xff128acc)).width(5));
    }
    @Override protected void onStart(){super.onStart(); if(map!=null)map.onStart();}
    @Override protected void onResume(){super.onResume(); if(map!=null)map.onResume();}
    @Override protected void onPause(){if(map!=null)map.onPause(); super.onPause();}
    @Override protected void onStop(){if(map!=null)map.onStop(); super.onStop();}
    @Override protected void onDestroy(){handler.removeCallbacksAndMessages(null); if(map!=null)map.onDestroy(); super.onDestroy();}
    @Override public void onLowMemory(){super.onLowMemory(); if(map!=null)map.onLowMemory();}

    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        EngineeringService.focus(this,focused);
    }
    @Override public boolean dispatchKeyEvent(android.view.KeyEvent event){
        EngineeringService.observeKey(this,event);
        return super.dispatchKeyEvent(event);
    }
}
