package cn.microsense.lab;

import java.util.ArrayDeque;

/** Short-lived in-memory six-axis buffer. Interpolate both streams onto a common 50 Hz clock. */
final class SignalBuffer {
    static final class Point{
        final long ns;
        final float[] xyz=new float[3];
        Point(long t,float[] v,double scale){
            ns=t;for(int i=0;i<3;i++)xyz[i]=(float)(v[i]*scale);
        }
    }
    final ArrayDeque<Point> accel=new ArrayDeque<>(),gyro=new ArrayDeque<>();
    void add(boolean a,long time,float[] v){
        ArrayDeque<Point> stream=a?accel:gyro;
        if(!stream.isEmpty() && time<=stream.getLast().ns)return;
        stream.addLast(new Point(time,v,a?1/9.80665:180/Math.PI));
        while(time-stream.getFirst().ns>13000000000L||stream.size()>1000)stream.removeFirst();
    }
    float[] window(long now){
        float[][] w=windows(now,1);
        return w==null?null:w[0];
    }
    float[][] windows(long now){
        return windows(now,4);
    }
    float[][] windows(long now,int count){
        if(accel.size()<2||gyro.size()<2)return null;
        long end=Math.min(accel.getLast().ns,gyro.getLast().ns);
        if(now-end>300000000L||end>now+100000000L)return null;
        Point[] a=accel.toArray(new Point[0]),g=gyro.toArray(new Point[0]);
        float[][] result=new float[count][900];
        for(int i=0;i<count;i++,end-=3000000000L){
            if(!fill(a,result[i],0,end)||!fill(g,result[i],3,end))
                return i==0?null:java.util.Arrays.copyOf(result,i);
        }
        return result;
    }
    private boolean fill(Point[] p,float[] out,int channel,long end){
        int j=1;
        for(int t=0;t<150;t++){
            long target=end-(149-t)*20000000L;
            while(j<p.length && p[j].ns<target)j++;
            if(j==p.length||target<p[j-1].ns||p[j].ns-p[j-1].ns>80000000L)return false;
            double u=(double)(target-p[j-1].ns)/(p[j].ns-p[j-1].ns);
            for(int c=0;c<3;c++)out[t*6+channel+c]=(float)(p[j-1].xyz[c]*(1-u)+p[j].xyz[c]*u);
        }
        return true;
    }
}
