package cn.microsense.lab;

import java.util.*;
/** Only consider continuous observations; absent frames are never "good posture". */
final class BodySession {
    int stable,drift,alerts,recovered,normal;
    long nearMs,downMs,leanMs;
    int cause;
    void recalibrate(){stable=drift=normal=cause=0;alarm=false;last=-1;}
    float base,y,tilt;
    long validMs,offsetMs,last=-1,lastNotice=-30000;
    boolean alarm;
    String update(long now,Landmarks.Reading r){
        long gap=last<0?0:now-last;last=now;
        if(r==null||gap>1800||gap<0){
            drift=normal=cause=0;alarm=false;last=-1;
            if(stable<3)stable=0;
            return "请正对镜头，保持光线充足";
        }
        if(stable<3){
            if(stable==0||Math.abs(r.eyes/base-1)>.1||Math.abs(r.y-y)>16){
                base=r.eyes;y=r.y;tilt=r.tilt;stable=1;
            }else{
                base=(base*stable+r.eyes)/(stable+1);y=(y*stable+r.y)/(stable+1);
                tilt=(tilt*stable+r.tilt)/(stable+1);stable++;
            }
            return stable==3?"已记录舒适位置":"请保持舒适坐姿";
        }
        validMs+=gap;
        boolean near=r.eyes>base*1.20,down=r.y>y+38,lean=Math.abs(r.tilt-tilt)>.23;
        if(!near&&!down&&!lean){
            if(alarm&&++normal<3)return "正在确认恢复位置";
            if(alarm)recovered++;
            drift=cause=0;alarm=false;return "与参照位置接近";
        }
        normal=0;
        int reason=near?1:down?2:3;
        if(reason!=cause){cause=reason;drift=0;}
        if(++drift<3)return "正在比对";
        offsetMs+=gap;
        if(near)nearMs+=gap;else if(down)downMs+=gap;else leanMs+=gap;
        if(!alarm&&now-lastNotice>=30000){alerts++;lastNotice=now;alarm=true;}
        return near?"靠得较近，试着拉开距离":down?"头部降低，试着抬起视线":"头部偏斜，试着回到中间";
    }
    static int contact(List<Long> t,List<Landmarks.Reading> data,int end){
        int first=end;
        while(first>=0&&data.get(first)!=null&&data.get(first).near()&&t.get(end)-t.get(first)<=3000){
            if(first<end&&(t.get(first+1)-t.get(first)>750||t.get(first+1)<=t.get(first)))break;
            first--;
        }
        return end-first>=3?(int)(t.get(end)-t.get(first+1)):0;
    }
    static int suggest(List<Long> t,List<Landmarks.Reading> data){
        int chosen=-1,best=599;
        for(int i=2;i<t.size();i++){
            int span=contact(t,data,i);
            if(t.get(i)-t.get(0)>=3000&&span>=best&&span>=600){best=span;chosen=i;}
        }
        return chosen;
    }
}
