package cn.microsense.lab;
import android.graphics.*;
import java.io.*;
public class Vision18 {
 public static void main(String[] args)throws Exception{
    try(Landmarks net=new Landmarks(name->new FileInputStream(name),true)){
        for(String path:args){
            Bitmap original=BitmapFactory.decodeFile(path);
            int w=original.getWidth(),h=original.getHeight();
            float scale=Math.min(320f/h,320f/w);
            Bitmap b=Bitmap.createScaledBitmap(original,Math.round(w*scale),Math.round(h*scale),true);
            Landmarks.Reading r=net.read(b);
            System.out.println(path+" "+b.getWidth()+"x"+b.getHeight()+" "+(r==null?"no face":"mouth "+r.mouthX+","+r.mouthY+" tip "+r.tipX+","+r.tipY+" relative "+r.distance));
        }
    }
 }
}
