package cn.microsense.lab;

import android.graphics.*;
import org.tensorflow.lite.Interpreter;
import java.io.*;
import java.nio.*;
import java.util.*;

/** CPU inference on the exact mirrored preview seen by the user. Pixel coordinates throughout. */
final class Landmarks implements AutoCloseable {
    interface Source { InputStream open(String name)throws IOException; }
    static final class Net implements AutoCloseable {
        final Interpreter model;
        final ByteBuffer input,weights;
        final int size;
        final Bitmap image;
        final Canvas canvas;
        final int[] rgb;
        final Map<Integer,Object> output=new HashMap<>();
        final float[][] values;
        final Paint filter=new Paint(Paint.FILTER_BITMAP_FLAG);
        Net(Source src,String name,int side,int... widths)throws IOException{
            size=side;
            try(InputStream in=src.open(name+".tflite");ByteArrayOutputStream tmp=new ByteArrayOutputStream()){
                byte[] buf=new byte[16384];int n;
                while((n=in.read(buf))!=-1)tmp.write(buf,0,n);
                weights=ByteBuffer.allocateDirect(tmp.size()).order(ByteOrder.nativeOrder());
                weights.put(tmp.toByteArray());weights.rewind();
            }
            model=new Interpreter(weights,new Interpreter.Options().setNumThreads(2));
            image=Bitmap.createBitmap(side,side,Bitmap.Config.ARGB_8888);
            canvas=new Canvas(image);rgb=new int[side*side];
            input=ByteBuffer.allocateDirect(rgb.length*12).order(ByteOrder.nativeOrder());
            values=new float[widths.length][];
            for(int i=0;i<widths.length;i++){
                values[i]=new float[widths[i]];
                output.put(i,ByteBuffer.allocateDirect(widths[i]*4).order(ByteOrder.nativeOrder()));
            }
        }
        void run(Bitmap b,Matrix transform,boolean signed){
            canvas.drawColor(Color.BLACK);canvas.drawBitmap(b,transform,filter);
            image.getPixels(rgb,0,size,0,0,size,size);
            input.rewind();
            float scale=signed?1/127.5f:1/255f,offset=signed?1:0;
            for(int p:rgb)for(int k=16;k>=0;k-=8)input.putFloat(((p>>k)&255)*scale-offset);
            input.rewind();
            for(Object o:output.values())((ByteBuffer)o).rewind();
            model.runForMultipleInputsOutputs(new Object[]{input},output);
            for(int i=0;i<values.length;i++){
                ByteBuffer buffer=(ByteBuffer)output.get(i);
                buffer.rewind();buffer.asFloatBuffer().get(values[i]);
            }
        }
        public void close(){model.close();image.recycle();}
    }
    final Net face;
    Net palm,fingers;
    Landmarks(Source src,boolean hand)throws IOException{
        face=new Net(src,"face",128,896*16,896);
        if(hand)try{
            palm=new Net(src,"hand_detector",192,2016*18,2016);
            fingers=new Net(src,"hand_landmarks_detector",224,63,1,1,63);
        }catch(IOException|RuntimeException|LinkageError e){close();throw e;}
    }
    public void close(){face.close();if(palm!=null)palm.close();if(fingers!=null)fingers.close();}
    static float[] box(Net net,Bitmap b,boolean facial){
        int size=net.size;
        float scale=size/(float)Math.max(b.getWidth(),b.getHeight());
        float px=(size-scale*b.getWidth())/2,py=(size-scale*b.getHeight())/2;
        Matrix m=new Matrix();m.setScale(scale,scale);m.postTranslate(px,py);
        net.run(b,m,facial);
        float[] scores=net.values[1],data=net.values[0];
        int best=-1;
        for(int i=0;i<scores.length;i++)if(scores[i]>.45f&&(best<0||scores[i]>scores[best]))best=i;
        if(best<0)return null;
        int width=facial?16:18,grid=size/8,split=2*grid*grid;
        int cell=best/2,stride=8;
        if(best>=split){cell=(best-split)/6;stride=16;grid/=2;}
        float x=(cell%grid+.5f)*stride-px,y=(cell/grid+.5f)*stride-py;
        float[] result=new float[width];
        for(int i=0;i<width;i++)result[i]=(data[best*width+i]+(i==2||i==3?0:i%2==0?x:y))/scale;
        return result;
    }
    static class Reading {
        float eyes,x,y,mouthX,mouthY,tilt;
        float tipX,tipY,distance=Float.POSITIVE_INFINITY;
        boolean hand;
        boolean near(){return hand&&distance<=.48f;}
    }
    Reading read(Bitmap b){
        float[] f=box(face,b,true);
        if(f==null)return null;
        Reading r=new Reading();
        r.eyes=(float)Math.hypot(f[6]-f[4],f[7]-f[5]);
        if(r.eyes<14)return null;
        r.x=(f[4]+f[6])/2;r.y=(f[5]+f[7])/2;
        r.tilt=(f[7]-f[5])/r.eyes;r.mouthX=f[10];r.mouthY=f[11];
        if(palm==null)return r;
        float[] p=box(palm,b,false);
        if(p==null)return r;
        float dx=p[8]-p[4],dy=p[9]-p[5],len=(float)Math.hypot(dx,dy);
        if(len<4||p[2]<8||p[3]<8)return r;
        float cos=-dy/len,sin=dx/len;
        float cx=p[0]+sin*p[3]*.5f,cy=p[1]-cos*p[3]*.5f;
        float s=224f/(Math.max(p[2],p[3])*2.6f);
        Matrix m=new Matrix();
        m.setValues(new float[]{s*cos,s*sin,112-s*(cos*cx+sin*cy),-s*sin,s*cos,112-s*(cos*cy-sin*cx),0,0,1});
        fingers.run(b,m,false);
        if(fingers.values[1][0]<.65f)return r;
        float[] xyz=fingers.values[0];
        for(int i=4;i<=20;i+=4){
            float a=(xyz[i*3]-112)/s,h=(xyz[i*3+1]-112)/s;
            float x=cx+cos*a-sin*h,y=cy+sin*a+cos*h;
            if(x<0||y<0||x>=b.getWidth()||y>=b.getHeight())continue;
            float d=(float)Math.hypot(x-r.mouthX,y-r.mouthY)/r.eyes;
            if(d<r.distance){r.hand=true;r.distance=d;r.tipX=x;r.tipY=y;}
        }
        return r;
    }
}
