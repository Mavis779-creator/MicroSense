package cn.microsense.lab;

import java.io.*;
import static cn.microsense.lab.Session.Kind.*;

public class Checks {
    public static void main(String[] args) throws Exception {
        Session.Gesture g=new Session.Gesture(8,500);
        g.begin(1,1,0); g.move(3,3,1); assert g.finish(200,false)==TAP;
        assert g.finish(201,false)==null;
        g.begin(1,1,0); g.move(30,3,1); g.move(1,1,1); assert g.finish(100,false)==SWIPE;
        g.begin(1,1,0); g.move(1,1,2); assert g.finish(100,false)==MULTI;
        g.begin(1,1,0); assert g.finish(200,true)==CANCEL;
        g.begin(1,1,0); assert g.finish(500,false)==HOLD;
        Session s=new Session(100,0,5,true);
        s.observe(CANCEL,120); s.observe(MULTI,130);
        for(int i=1;i<5;i++) assert !s.observe(TAP,100+i*100);
        assert !s.observe(SWIPE,8500) && s.streak==1;
        for(int i=1;i<5;i++) assert s.observe(TAP,8500+i*100)==(i==4);
        assert s.total()==9 && s.longest==400;
        assert !s.observe(TAP,8910) && s.total()==9;
        assert !s.respond("invalid","accept",8950);
        assert s.respond("e2","snooze",9000);
        assert !s.respond("e2","accept",9100);
        for(int i=1;i<60;i++) assert !s.observe(TAP,9000+i*1000);
        assert s.observe(TAP,69000);
        assert s.respond("e5","accept",70000);
        int n=s.total();
        assert !s.observe(SWIPE,89999) && s.total()==n;
        s.tick(90000);
        assert s.restUntil==0 && s.events.size()==7;
        for(int i=1;i<10;i++) assert !s.observe(TAP,90000+i*1000);
        assert s.observe(SWIPE,100000);
        assert s.respond("e9","false_positive",100001);
        s.stop(101000);
        assert !s.observe(TAP,103000) && s.elapsed==100900;
        Session off=new Session(0,0,5,false);
        for(int i=0;i<60;i++) assert !off.observe(TAP,100*i);
        Session interrupted=new Session(0,0,1,true);
        assert interrupted.observe(TAP,5);
        interrupted.respond("e2","accept",6); interrupted.stop(7);
        assert interrupted.events.get(3).value.equals("interrupted");
        Session unanswered=new Session(0,0,1,true);
        assert unanswered.observe(TAP,5); unanswered.stop(8);
        assert unanswered.events.size()==2;
        Session trial=new Session(0,0,5,true,Session.Mode.TAP20);
        for(int i=0;i<20;i++) assert !trial.observe(TAP,100*i);
        assert trial.total()==20 && trial.events.isEmpty();
        Session idle=new Session(100,0,5,true,Session.Mode.IDLE60);
        idle.observe(SWIPE,300); idle.observe(TAP,60100); idle.stop(61000);
        assert idle.total()==1 && idle.completed && idle.elapsed==60000;
        Session early=new Session(0,0,5,true,Session.Mode.IDLE60);
        early.stop(59999); assert !early.completed;
        ScreenIntervals screen=new ScreenIntervals(1000);
        screen.change(100,true); screen.change(1200,true); screen.change(1500,false);
        screen.change(1600,true); screen.finish(1900,true);
        assert screen.current==300 && screen.longest==500 && screen.total==800;
        ScreenIntervals partial=new ScreenIntervals(1000);
        partial.change(1200,false); partial.finish(1500,true);
        assert partial.partial && partial.intervals==0;
        System.out.println("PASS gestures, interruption, cooldown, snooze, rest, clock and screen aggregation");
        HabitNet net=new HabitNet(new FileInputStream("assets/habit.bin"));
        float diff=0;
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream("tests/reference.bin")))) {
            for(int j=0;j<10;j++) {
                float[] window=new float[900];
                for(int i=0;i<900;i++) window[i]=in.readFloat();
                float[] p=net.predict(window);
                for(float v:p) diff=Math.max(diff, Math.abs(v-in.readFloat()));
            }
            assert in.read()==-1;
        }
        assert diff<1e-5 : diff;
        try { net.predict(new float[1]); throw new AssertionError(); } catch (IllegalArgumentException expected) {}
        float[] bad=new float[900]; bad[0]=Float.NaN;
        try { net.predict(bad); throw new AssertionError(); } catch (IllegalArgumentException expected) {}
        System.out.println("PASS 10 windows / 80 probabilities. Max abs error: "+diff);
        WristModel wrist=new WristModel(new FileInputStream("assets/wrist.bin"));
        for(String path:new String[]{"tests/wrist-reference.bin","build/wrist-local.bin"}){
            if(path.startsWith("build/") && !new File(path).exists())continue;
            int rows=0;double err=0;
            try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(path)))){
                float[][] past=new float[4][];
                while(in.available()>0){
                    int k=path.startsWith("build/")?in.readUnsignedByte():1;
                    System.arraycopy(past,0,past,1,3);
                    float[] a=past[0]=new float[900];
                    for(int i=0;i<a.length;i++)a[i]=in.readFloat();
                    err=Math.max(err,Math.abs(wrist.score(java.util.Arrays.copyOf(past,k))-in.readFloat()));
                    rows++;
                }
            }
            System.out.println("Wrist Java vs sklearn: "+rows+" windows, max abs error="+err);
            assert rows>0 && err<1e-5;
        }
        File local=new File("build/personal-local.bin");
        if(local.exists()){
            int checked=0;double worst=0;
            try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(local)))){
                while(in.available()>0){
                    double[][] refs=new double[7][112];
                    for(double[] a:refs)for(int j=0;j<112;j++)a[j]=in.readDouble();
                    for(int k=in.readInt();k>0;k--){
                        double[] z=new double[112];for(int i=0;i<112;i++)z[i]=in.readDouble();
                        worst=Math.max(worst,Math.abs(Personal.adjust(in.readDouble(),z,refs)-in.readDouble()));checked++;
                    }
                }
            }
            assert checked==4574 && worst<1e-8;
            System.out.println("Personal Java vs Python: "+checked+" windows, max abs error="+worst);
        }
        WristMotion wristState=new WristMotion();
        float[] still=new float[900],waves=new float[900],small=new float[900];
        for(int j=0;j<150;j++){
            still[j*6+2]=small[j*6+2]=waves[j*6+2]=1;
            waves[j*6+3]=(float)(30*Math.sin(j*Math.PI/10));small[j*6+4]=(float)(5*Math.sin(j*.31));
        }
        int alerts=0;
        for(int i=0;i<520;i++)alerts+=wristState.update(still,i*3000L,true,true,false,5);
        assert alerts==1&&wristState.state==WristMotion.STILL;
        wristState.update(still,1560000L,false,true,false,5);assert wristState.span==0;
        for(int i=0;i<60;i++)assert wristState.update(still,i*3000L,true,false,false,5)==0;
        assert wristState.state==0;
        wristState.reset();alerts=0;
        for(int i=0;i<520;i++)alerts+=wristState.update(waves,i*3000L,true,true,false,5);
        assert alerts==6&&wristState.state==WristMotion.REPEAT;
        wristState.update(small,1600000L,true,true,false,5);
        assert wristState.span==3&&wristState.state==WristMotion.FIXED;
        wristState.update(small,1603000L,true,true,true,5);assert wristState.state==WristMotion.WRITING;
        double[] q=new double[112];double[][] templates=new double[15][];
        templates[12]=q;
        assert !Personal.writing(q,templates);
        for(int label:new int[]{4,13,14}){templates[label]=new double[112];java.util.Arrays.fill(templates[label],1.);}
        assert Personal.writing(q,templates);
        templates[13]=q;assert !Personal.writing(q,templates);
        System.out.println("PASS watch off-body, stationary, repetition, posture, calibrated writing gate, reminders and gaps");
        SignalBuffer buf=new SignalBuffer();
        assert buf.window(0)==null;
        for(int i=0;i<165;i++){
            buf.add(true,i*20000000L,new float[]{9.80665f,0,0});
            buf.add(false,i*20000000L+1000000L,new float[]{0,0,1});
        }
        float[] input=buf.window(3300000000L);
        assert input!=null && Math.abs(input[0]-1)<1e-5 && Math.abs(input[5]-57.29578)<1e-4;
        assert buf.window(4300000000L)==null;
        for(int i=165;i<620;i++){
            buf.add(true,i*20000000L,new float[]{0,0,9.80665f});
            buf.add(false,i*20000000L,new float[]{0,0,0});
        }
        assert buf.windows(12400000000L).length==4;
        for(int i=670;i<840;i++){
            buf.add(true,i*20000000L,new float[]{0,0,9.80665f});
            buf.add(false,i*20000000L,new float[]{0,0,0});
        }
        assert buf.windows(16800000000L).length==1;
    }
}
