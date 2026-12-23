package cn.microsense.lab;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import org.json.*;
import java.io.*;
import java.util.*;

/** IO executor only. Samples are user-selected, non-overlapping, resampled phone IMU segments. */
final class Personal {
    static final String[] LABELS={"咬指甲","揉耳","揉额","拉头发","静坐","摸后颈","手指轻敲","喝水","托腮","扶眼镜","手靠嘴","其他动作","手写","键盘打字","翻书","摸脸"};
    static final int MAX=60;
    static double distance(double[] a,double[] b){
        double total=0;
        for(int j=0;j<112;j++)total+=Math.abs(a[j]-b[j])*(j<3?10:1);
        return total/112;
    }
    static double adjust(double base,double[] z,double[][] templates){
        if(templates[0]==null)return base;
        double negative=Double.POSITIVE_INFINITY;
        int n=0;
        for(int i=1;i<templates.length;i++)if(templates[i]!=null){
            n++;negative=Math.min(negative,distance(z,templates[i]));
        }
        if(n<3)return base;
        double positive=distance(z,templates[0]);
        double delta=Math.max(-3,Math.min(3,6*Math.log((negative+.02)/(positive+.02))));
        double p=Math.min(1-1e-8,Math.max(1e-8,base));
        return 1/(1+(1-p)/p*Math.exp(-delta));
    }
    static float[][] unpack(byte[] bytes)throws IOException{
        float[][] windows=new float[4][900];
        try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(bytes))){
            for(int j=3;j>=0;j--)for(int i=0;i<900;i++)windows[j][i]=in.readFloat();
        }
        return windows;
    }
    static double[][] templates(History db,WristModel model)throws Exception{
        Brief.Profile profile=model.brief==null?null:model.brief.new Profile();
        double[] shortRef=new double[112];
        double[][] out=new double[LABELS.length][];int[] n=new int[out.length];
        try(Cursor c=db.getReadableDatabase().rawQuery("SELECT label,imu FROM samples",null)){
            while(c.moveToNext()){
                int i=c.getInt(0);float[][] windows=unpack(c.getBlob(1));
                if(profile!=null)profile.add(i,windows);
                double[] z=model.standardize(windows);
                if(i==0&&model.contrast!=null){
                    double[] x=model.contrast.encode(windows[0]);
                    for(int j=0;j<112;j++)shortRef[j]+=x[j];
                }
                if(n[i]++==0)out[i]=new double[112];
                for(int j=0;j<112;j++)out[i][j]+=z[j];
            }
        }
        for(int i=0;i<n.length;i++)if(n[i]>0)for(int j=0;j<112;j++)out[i][j]/=n[i];
        if(profile!=null)model.brief.profile=profile;
        if(model.contrast!=null){
            if(n[0]>0)for(int j=0;j<112;j++)shortRef[j]/=n[0];
            model.contrast.target=n[0]==0?null:shortRef;
        }
        return out;
    }
    static boolean writing(double[] z,double[][] refs){
        if(refs[12]==null||refs[4]==null||refs[13]==null||refs[14]==null)return false;
        double target=distance(z,refs[12]);
        if(target>.85)return false;
        for(int i=0;i<refs.length;i++)if(i!=12&&refs[i]!=null&&target+.04>=distance(z,refs[i])*.85)return false;
        return true;
    }
    static void add(History db,int label,float[][] windows,long end)throws Exception{
        if(label<0||label>=LABELS.length||windows==null||windows.length!=4)throw new IllegalArgumentException();
        SQLiteDatabase sql=db.getWritableDatabase();
        try(Cursor c=sql.rawQuery("SELECT COUNT(*),MAX(time) FROM samples",null)){
            c.moveToFirst();
            if(c.getInt(0)>=MAX||c.getLong(1)>end-12000)throw new IllegalStateException();
        }
        ByteArrayOutputStream buf=new ByteArrayOutputStream();
        try(DataOutputStream out=new DataOutputStream(buf)){
            for(int j=3;j>=0;j--){
                WristModel.features(windows[j]);
                for(float f:windows[j])out.writeFloat(f);
            }
        }
        ContentValues row=new ContentValues();
        row.put("time",end);row.put("label",label);row.put("imu",buf.toByteArray());
        sql.insertOrThrow("samples",null,row);
    }
    static JSONObject profile(History db, WristModel model,float[][] signal)throws Exception{
        int[] counts=new int[LABELS.length];
        double[][] templates=new double[LABELS.length][];
        int kinds=0,total=0;long latest=0;
        try(Cursor c=db.getReadableDatabase().rawQuery("SELECT label,time,imu FROM samples ORDER BY time",null)){
            while(c.moveToNext()){
                int a=c.getInt(0);
                if(counts[a]++==0){if(a!=0)kinds++;templates[a]=new double[112];}
                total++;latest=c.getLong(1);
                if(signal!=null){
                    double[] z=model.standardize(unpack(c.getBlob(2)));
                    for(int i=0;i<112;i++)templates[a][i]+=z[i];
                }
            }
        }
        boolean ready=counts[0]>0&&kinds>=3;
        JSONObject result=new JSONObject().put("labels",new JSONArray(Arrays.asList(LABELS))).put("counts",new JSONArray(counts))
            .put("total",total).put("ready",ready).put("latest",latest);
        if(signal!=null&&signal.length==4&&ready){
            for(int i=0;i<counts.length;i++)if(counts[i]>0)
                for(int j=0;j<112;j++)templates[i][j]/=counts[i];
            result.put("adjusted",adjust(model.score(signal),model.standardize(signal),templates));
        }
        return result;
    }
    static void export(History db,OutputStream output)throws Exception{
        try(Writer out=new BufferedWriter(new OutputStreamWriter(output,"UTF-8"));
            Cursor c=db.getReadableDatabase().rawQuery("SELECT time,label,imu FROM samples ORDER BY time",null)){
            out.write("sample,end_unix_ms,label,offset_ms,ax_g,ay_g,az_g,gx_deg_s,gy_deg_s,gz_deg_s\n");
            int id=0;
            while(c.moveToNext()){
                String prefix=(++id)+","+c.getLong(0)+","+LABELS[c.getInt(1)]+",";
                try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(c.getBlob(2)))){
                    for(int i=0;i<600;i++){
                        out.write(prefix+i*20);
                        for(int j=0;j<6;j++)out.write(","+Float.toString(in.readFloat()));
                        out.write("\n");
                    }
                }
            }
        }
    }
}
