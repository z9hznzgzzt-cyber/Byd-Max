package com.bydmax.app;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import static com.bydmax.app.VehicleCapabilities.Operation.*;

@android.annotation.SuppressLint("ViewConstructor")
final class CabinView extends View {
    private final VehicleCommandController c;
    private final Bitmap cabin;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final Path path=new Path();
    private final RectF bounds=new RectF();
    private float phase;
    private long last;

    CabinView(Context context,boolean light,VehicleCommandController commands) {
        super(context);
        c=commands;
        BitmapFactory.Options opts=new BitmapFactory.Options();
        opts.inSampleSize=2;
        cabin=BitmapFactory.decodeResource(getResources(),light?R.drawable.cabin_3d_light:R.drawable.cabin_3d_dark,opts);
        setContentDescription("Cabine e fluxo de ar");
    }

    @Override protected void onDraw(@androidx.annotation.NonNull Canvas canvas) {
        int w=getWidth(),h=getHeight();
        if(w==0||h==0) return;
        float scale=Math.min(w/620f,h/349f);
        canvas.save();
        canvas.translate((w-620*scale)/2,(h-349*scale)/2);
        canvas.scale(scale,scale);
        bounds.set(0,0,620,349);
        paint.setAlpha(255);
        canvas.drawBitmap(cabin,null,bounds,paint);
        int fan=c.airflowLevel();
        if(fan>0 && isShown() && getWindowVisibility()==VISIBLE) {
            long now=android.os.SystemClock.uptimeMillis();
            phase=(phase+Math.min(80,now-last)*(fan==8?4:fan)/3400f)%1;
            last=now;
            if(c.on(FACE)) {
                stream(canvas,154,150,175,229,true);
                stream(canvas,296,210,234,283,true);
                stream(canvas,323,210,386,283,false);
                stream(canvas,461,150,445,229,false);
            }
            if(c.on(GLASS)||c.on(FRONT)) {
                stream(canvas,254,123,229,52,true);
                stream(canvas,365,123,391,52,false);
            }
            if(c.on(FEET)) {
                stream(canvas,237,232,187,278,true);
                stream(canvas,382,232,432,278,false);
            }
            if(c.on(FACE)||c.on(GLASS)||c.on(FRONT)||c.on(FEET)) postInvalidateDelayed(33);
        }
        canvas.restore();
    }

    private void stream(Canvas canvas,float x,float y,float endX,float endY,boolean left) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(c.get(left?DRIVER:PASSENGER)>25?0xffff593c:0xff159fff);
        for(int lane=-2;lane<=2;lane++) {
            for(int i=0;i<3;i++) {
                float t=(phase+i/3f+Math.abs(lane)*.035f)%1;
                path.reset();
                for(int k=0;k<=5;k++) {
                    float u=Math.min(1,t+k*.042f);
                    float px=x+(endX-x)*u+lane*(3+u*6);
                    float py=y+(endY-y)*u+(endY>y?1:-1)*9*u*(1-u);
                    if(k==0) path.moveTo(px,py); else path.lineTo(px,py);
                }
                paint.setStrokeWidth(7);
                paint.setAlpha((int)(44*(1-t)));
                canvas.drawPath(path,paint);
                paint.setStrokeWidth(2);
                paint.setAlpha((int)(210*(1-t)));
                canvas.drawPath(path,paint);
            }
        }
    }
}
