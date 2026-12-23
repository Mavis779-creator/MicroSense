package cn.microsense.lab;

/** Pure 50 Hz / 3 s wrist window classifier. Output describes movement, never injury. */
final class WristMotion {
    static final int UNKNOWN=0, STILL=1, FIXED=2, REPEAT=3, FREE=4, WRITING=5;
    static final String[] LABEL={"待确认佩戴或数据不足","腕部静止","固定朝向微动","重复摆动","一般活动","疑似书写微动"};
    int state,grade,span,quiet,other,stillRun;
    long previous=-1;
    double[] anchor;
    final int[] seconds=new int[LABEL.length];
    void reset(){
        state=UNKNOWN;grade=span=quiet=other=stillRun=0;anchor=null;previous=-1;
    }
    static double angle(double[] a,double[] b){
        double xy=0,x=0,y=0;
        for(int i=0;i<3;i++){xy+=a[i]*b[i];x+=a[i]*a[i];y+=b[i]*b[i];}
        return Math.toDegrees(Math.acos(Math.max(-1,Math.min(1,xy/Math.sqrt(x*y+1e-12)))));
    }
    static boolean periodic(float[] w){
        double best=0;
        for(int axis=3;axis<6;axis++){
            double mean=0;for(int i=0;i<150;i++)mean+=w[i*6+axis]/150.;
            for(int lag=12;lag<=48;lag++){
                double a=0,b=0,ab=0;
                for(int i=lag;i<150;i++){
                    double x=w[i*6+axis]-mean,y=w[(i-lag)*6+axis]-mean;
                    a+=x*x;b+=y*y;ab+=x*y;
                }
                if(a>400&&b>400)best=Math.max(best,ab/Math.sqrt(a*b));
            }
        }
        return best>.73;
    }
    int update(float[] w,long now,boolean on,boolean wearSensor,boolean writing,int first){
        if(!on||w==null||w.length!=900||now<=previous){reset();return 0;}
        if(previous>=0&&now-previous<2800)return 0;
        if(previous>=0&&now-previous>3800)reset();
        previous=now;
        double[] mean=new double[3];
        double power=0,g=0,tilt=0;
        for(int i=0;i<900;i+=6)for(int k=0;k<3;k++){
            double a=w[i+k],v=w[i+k+3];
            mean[k]+=a/150;power+=a*a/150;g+=v*v/150;
        }
        if(!Double.isFinite(power+g)||power<.36||power>9){reset();return 0;}
        double variance=power;
        for(double a:mean)variance-=a*a;
        double movement=Math.sqrt(Math.max(0,variance)),gyro=Math.sqrt(g);
        for(int j=0;j<150;j+=25){
            double[] m=new double[3];
            for(int i=j;i<j+25;i++)for(int k=0;k<3;k++)m[k]+=w[i*6+k]/25.;
            tilt=Math.max(tilt,angle(m,mean));
        }
        if(!wearSensor&&movement<.005&&gyro<.45)quiet+=3;else quiet=0;
        if(quiet>=60){state=UNKNOWN;span=grade=0;anchor=null;return 0;}
        if(anchor==null)anchor=mean;
        boolean fixed=tilt<13&&angle(anchor,mean)<18;
        int next;
        if(movement<.014&&gyro<2&&fixed)next=STILL;
        else if(movement<.22&&gyro<65&&fixed&&writing)next=WRITING;
        else if(gyro>=8&&gyro<170&&movement<.55&&periodic(w))next=REPEAT;
        else if(movement<.20&&gyro<60&&fixed)next=FIXED;
        else next=FREE;
        seconds[next]+=3;
        // A stationary break must never turn into accumulated repetitive work.
        if(next==STILL){
            if(stillRun==0){span=grade=0;}
            stillRun+=3;
        }else{
            if(stillRun>=12){span=grade=0;}
            stillRun=0;
        }
        state=next;
        if(next==FREE){
            if(!fixed)anchor=mean;
            other+=3;
            if(other>=12){span=grade=0;anchor=mean;}
            return 0;
        }
        other=0;span+=3;
        // Without a wear sensor, pure stillness is recorded conservatively but never alerts.
        int target=span<first*60?0:Math.min(3,1+(span-first*60)/600);
        if(next==STILL)target=wearSensor?Math.min(1,target):0;
        if(target>grade){grade=target;return target;}
        return 0;
    }
}
