package cn.microsense.lab;

import java.util.*;
import org.json.*;
import android.database.Cursor;
import android.content.Context;

/** Review one selected clip, never feed its annotation or the recording suggestion into the prediction. */
final class Fusion {
    static final int[] classes={0,7,8,15};
    static final class Clip {
        final String side,id,person;
        final double[] wrist=new double[18],vision=new double[12];
        final int rtt;
        int visible,close,bins;
        boolean quality;
        Clip(JSONObject row)throws JSONException{
            side=row.getString("side");id=row.getString("id");person=row.getString("participant");
            rtt=row.getInt("rttMs");
            JSONArray imu=row.getJSONArray("imu"),frames=row.getJSONArray("frames");
            if(imu.length()!=900||frames.length()<6||rtt<0||rtt>300)return;
            int[] count=new int[3];
            long prev=-3000;
            for(int i=0;i<frames.length();i++){
                JSONArray v=frames.getJSONArray(i);
                long t=v.getLong(0);
                if(t>0||t-prev>750||(i>0&&t<=prev)||t< -3000)return;
                prev=t;
                if(v.length()!=8)continue;
                double span=v.getDouble(1),d=v.getDouble(7);
                if(span<14||d<0||!Double.isFinite(d))return;
                int k=Math.min(2,(int)(t+3000)/1000);
                count[k]++;visible++;
                int a=k*4;
                vision[a]+=Math.min(2,d);
                vision[a+1]+=Math.min(1.5,Math.abs(v.getDouble(5)-v.getDouble(3))/span);
                vision[a+2]+=Math.max(-1.5,Math.min(1.5,(v.getDouble(6)-v.getDouble(4))/span));
                if(d<=.48){vision[a+3]++;close++;}
            }
            for(int k=0;k<3;k++){
                if(count[k]==0)return;
                bins++;
                for(int j=0;j<4;j++)vision[k*4+j]/=count[k];
                double[] avg=new double[3];
                double spin=0,acc=0,jerk=0;
                for(int t=k*50;t<(k+1)*50;t++)for(int a=0;a<3;a++){
                    double x=imu.getDouble(t*6+a),g=imu.getDouble(t*6+3+a);
                    if(!Double.isFinite(x)||!Double.isFinite(g))return;
                    avg[a]+=x/50;spin+=g*g/50;acc+=x*x/50;
                    if(t>k*50){double z=x-imu.getDouble((t-1)*6+a);jerk+=z*z/49;}
                }
                for(int a=0;a<3;a++){wrist[k*6+a]=avg[a];acc-=avg[a]*avg[a];}
                wrist[k*6+3]=Math.log1p(40*Math.sqrt(Math.max(0,acc)))/3;
                wrist[k*6+4]=Math.log1p(Math.sqrt(spin)/5)/3;
                wrist[k*6+5]=Math.log1p(40*Math.sqrt(jerk))/3;
            }
            quality=prev==0&&visible>=5&&visible*2>=frames.length();
        }
        double dist(Clip ref){
            double a=0,b=0;
            for(int i=0;i<wrist.length;i++)a+=Math.abs(wrist[i]-ref.wrist[i]);
            for(int i=0;i<vision.length;i++)b+=Math.abs(vision[i]-ref.vision[i]);
            return .55*a/wrist.length+.45*b/vision.length;
        }
    }
    static final class Vote {
        final Clip query;
        final double[][] near=new double[4][2];
        Vote(Clip q){query=q;for(double[] n:near)Arrays.fill(n,Double.POSITIVE_INFINITY);}
        void add(Clip r,int label){
            if(!r.quality||r.id.equals(query.id)||!r.person.equals(query.person)||!r.side.equals(query.side)
                    ||Arrays.equals(r.wrist,query.wrist))return;
            for(int k=0;k<4;k++)if(classes[k]==label){
                double d=query.dist(r);
                if(d<near[k][0]){near[k][1]=near[k][0];near[k][0]=d;}
                else if(d<near[k][1])near[k][1]=d;
            }
        }
        String result(){
            if(!query.quality)return query.rtt>300?"时间偏差风险较高，暂不判断":"手指或脸部遮挡，暂不判断";
            double best=Double.MAX_VALUE,next=best;int k=-1,missing=0;
            for(int i=0;i<4;i++){
                for(double d:near[i])if(!Double.isFinite(d))missing++;
                double d=(near[i][0]+near[i][1])/2;
                if(d<best){next=best;best=d;k=i;}else next=Math.min(next,d);
            }
            if(missing>0)return "同侧历史对照还差 "+missing+" 段";
            if(k<0||best>.30||best+.035>=next||best>.83*next)return "动作相似，暂不判断";
            if(k==0&&(query.close<3||query.vision[7]+query.vision[11]<.6))return "嘴部接近证据不足";
            return "更接近"+Personal.LABELS[classes[k]]+" · 仅供复核";
        }
    }
    static JSONObject review(Context ctx,String person)throws Exception{
        try(PairedData.Records db=new PairedData.Records(ctx);
            Cursor rows=db.getReadableDatabase().rawQuery("SELECT body FROM clips WHERE participant=? ORDER BY rowid DESC LIMIT 201",new String[]{person})){
            if(!rows.moveToFirst())return new JSONObject().put("message","先保存一段配对数据");
            Clip q=new Clip(new JSONObject(rows.getString(0)));
            Vote v=new Vote(q);
            if(q.quality)while(rows.moveToNext()){
                JSONObject r=new JSONObject(rows.getString(0));
                v.add(new Clip(r),r.getInt("label"));
            }
            return new JSONObject().put("message",v.result()).put("side",q.side).put("visible",q.visible)
                .put("near",q.close).put("rtt",q.rtt).put("id",q.id);
        }
    }
}
