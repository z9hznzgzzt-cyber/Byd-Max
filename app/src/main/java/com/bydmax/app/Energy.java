package com.bydmax.app;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.content.ContentValues;
import java.math.*;
import java.util.*;

final class Energy {
    static final String[] PERIODS = {"Hoje","7 dias","30 dias","Tudo"};
    static final String[] REFS = {"Últimos 50 km","Última recarga","Último abastecimento","Desde a restauração"};

    static long from(int period,long now) {
        if (period == 3) return 0;
        Calendar date = Calendar.getInstance();
        date.setTimeInMillis(now);
        date.set(Calendar.HOUR_OF_DAY,0);
        date.set(Calendar.MINUTE,0);
        date.set(Calendar.SECOND,0);
        date.set(Calendar.MILLISECOND,0);
        date.add(Calendar.DATE,period == 1 ? -6 : period == 2 ? -29 : 0);
        return date.getTimeInMillis();
    }

    static long cents(BigDecimal amount,long micros) {
        return amount.multiply(BigDecimal.valueOf(micros,4)).setScale(0,RoundingMode.HALF_UP).longValueExact();
    }

    static String money(Long cents) {
        return cents == null ? "—" : "R$ "+BigDecimal.valueOf(cents,2).toPlainString().replace('.',',');
    }

    static void save(SQLiteDatabase db,long id,ContentValues values) {
        db.beginTransaction();
        try {
            if (id < 0) db.insertOrThrow("energy_logs",null,values);
            else if (values == null) db.delete("energy_logs","id=?",new String[]{""+id});
            else db.update("energy_logs",values,"id=?",new String[]{""+id});
            for (String kind : new String[]{"charge","fuel"}) {
                db.delete("consumption_markers","kind=?",new String[]{kind});
                db.execSQL("INSERT INTO consumption_markers(kind,recorded_at,odometer_km,energy_log_id) "
                        +"SELECT kind,recorded_at,odometer_km,id FROM energy_logs WHERE kind=? "
                        +"ORDER BY recorded_at DESC,id DESC LIMIT 1",new Object[]{kind});
            }
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    static long reference(SQLiteDatabase db,int ref) {
        if (ref != 0) {
            String kind = new String[]{"","charge","fuel","reset"}[ref];
            try (Cursor c=db.rawQuery("SELECT recorded_at FROM consumption_markers WHERE kind=?",new String[]{kind})) {
                return c.moveToFirst() ? c.getLong(0) : ref == 3 ? 0 : -1;
            }
        }
        double remaining=50000;
        try (Cursor c=db.rawQuery("SELECT started_at,ended_at,distance_m FROM trips WHERE pending=0 AND distance_m>0 ORDER BY started_at DESC,id DESC",null)) {
            while (c.moveToNext()) {
                double distance=c.getDouble(2);
                if (distance >= remaining) return c.getLong(1)-Math.round((c.getLong(1)-c.getLong(0))*remaining/distance);
                remaining-=distance;
            }
        }
        return 0;
    }

    static double km(SQLiteDatabase db,long start,long now) {
        try (Cursor c=db.rawQuery("SELECT SUM(distance_m*CASE WHEN started_at<? AND ended_at>started_at "
                +"THEN (ended_at-?)*1.0/(ended_at-started_at) ELSE 1 END) FROM trips "
                +"WHERE pending=0 AND ended_at>? AND started_at<=?",new String[]{""+start,""+start,""+start,""+now})) {
            c.moveToFirst();
            return c.isNull(0) ? Double.NaN : c.getDouble(0)/1000;
        }
    }

    // Entre dois tanques cheios ou dois finais de carga com o mesmo SOC.
    static String consumption(SQLiteDatabase db,UnitManager units,boolean fuel,long start,long now) {
        double baseline=-1, amount=0, total=0, distance=0;
        int soc=-1;
        try (Cursor c=db.rawQuery("SELECT amount,odometer_km,full_tank,end_soc FROM energy_logs "
                +"WHERE kind=? AND recorded_at BETWEEN ? AND ? ORDER BY recorded_at,id",
                new String[]{fuel?"fuel":"charge",""+start,""+now})) {
            while (c.moveToNext()) {
                amount+=c.getDouble(0);
                if (c.isNull(1) || (fuel ? c.getInt(2)==0 : c.isNull(3))) continue;
                double odo=c.getDouble(1);
                if (baseline>=0 && odo>baseline && (fuel || soc==c.getInt(3))) {
                    distance+=odo-baseline;
                    total+=amount;
                }
                if (fuel || baseline<0 || soc==c.getInt(3) || odo<=baseline) {
                    amount=0;
                    baseline=odo;
                    soc=c.getInt(3);
                }
            }
        }
        return units.consumption(fuel,total,distance);
    }

    static String summary(SQLiteDatabase db,UnitManager units,int period,int ref,long now) {
        long start=from(period,now);
        double distance=km(db,start,now);
        Long[] costs=new Long[2];
        String[] amounts={"—","—"};
        boolean known=true;
        try (Cursor c=db.rawQuery("SELECT kind,SUM(amount),SUM(total_cost_cents),COUNT(*),COUNT(total_cost_cents) "
                +"FROM energy_logs WHERE recorded_at BETWEEN ? AND ? GROUP BY kind",new String[]{""+start,""+now})) {
            while (c.moveToNext()) {
                int i="fuel".equals(c.getString(0)) ? 1 : 0;
                amounts[i]=UnitManager.decimal(c.getDouble(1))+(i==1?" L":" kWh");
                if (c.getLong(3)==c.getLong(4)) costs[i]=c.getLong(2);
                else known=false;
            }
        }
        Long sum=null;
        if (known && (costs[0]!=null || costs[1]!=null))
            sum=(costs[0]==null?0:costs[0])+(costs[1]==null?0:costs[1]);
        long mark=reference(db,ref);
        double covered=mark<0?Double.NaN:km(db,mark,now);
        String electric=mark<0?"—":consumption(db,units,false,mark,now);
        String fuel=mark<0?"—":consumption(db,units,true,mark,now);
        return "GPS · "+(Double.isNaN(distance)?"—":units.format(distance))
                +"\nRegistros manuais · "+PERIODS[period]
                +"\nRecargas   "+amounts[0]+"   ·   "+money(costs[0])
                +"\nAbastecimentos   "+amounts[1]+"   ·   "+money(costs[1])
                +"\nTotal registrado   "+money(sum)
                +"\nDesembolso estimado   "+(sum==null || !(distance>0) ? "—" :
                "R$ "+UnitManager.decimal(sum/100.0/units.distance(distance))+"/"+units.length())
                +"\n\nEstimativas · "+REFS[ref]
                +"\nDistância de referência   "+(Double.isNaN(covered)?"—":units.format(covered))
                +"\nElétrico   "+electric+"     Combustível   "+fuel
                +"\n— Dados insuficientes. Registre o odômetro em dois tanques cheios ou recargas com o mesmo nível final.";
    }
}
