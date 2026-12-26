package cn.microsense.lab;

import android.content.Context;
import android.content.SharedPreferences;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={28,36}, manifest=Config.NONE)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
public class DailyStoreTest {
    Context context;
    SharedPreferences prefs;
    @Before public void reset(){
        context=RuntimeEnvironment.getApplication();
        prefs=WristLink.store(context);
        prefs.edit().clear().commit();
        DailyStore.clear(context);
    }
    @After public void cleanup(){reset();}
    @Test public void archivesAfterRotationAndUpdatesFeedback()throws Exception{
        String id=UUID.randomUUID().toString(),date=LocalDate.now().minusDays(1).toString();
        long t=LocalDate.parse(date).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()+60000;
        JSONObject e=new JSONObject().put("id",id).put("t",t).put("kind","习惯").put("detail","疑似咬指甲").put("seconds",4);
        prefs.edit().putString("journal",new JSONArray().put(e).toString()).commit();
        DailyStore.capture(context);DailyStore.capture(context);
        e.put("seconds",8);
        prefs.edit().putString("journal",new JSONArray().put(e).toString()).commit();
        DailyStore.capture(context);
        prefs.edit().remove("journal").commit();
        DailyStore.feedback(context,id,"是");
        JSONObject day=DailyStore.day(context,date);
        JSONArray events=day.getJSONArray("events");
        assertEquals(1,events.length());assertEquals(8,events.getJSONObject(0).getInt("seconds"));
        assertEquals("是",events.getJSONObject(0).getString("answer"));
        JSONObject args=new JSONObject().put("eventId",id).put("mood","紧张").put("scene","学习").put("intensity",3);
        DailyStore.addEmotion(context,args);
        JSONObject updated=DailyStore.addEmotion(context,args.put("mood","平静"));
        JSONArray moods=DailyStore.day(context,date).getJSONArray("emotions");
        assertEquals(1,moods.length());assertEquals("平静",moods.getJSONObject(0).getString("mood"));
        assertEquals(t,moods.getJSONObject(0).getLong("t"));
        DailyStore.removeEmotion(context,updated.getString("id"));
        assertEquals(0,DailyStore.day(context,date).getJSONArray("emotions").length());
        DailyStore.clear(context);
        assertEquals(0,DailyStore.day(context,date).getJSONArray("events").length());
    }
    @Test public void localArchiveSurvivesRotationAndFiltersPrivateFields()throws Exception{
        String id=UUID.randomUUID().toString();
        JSONObject item=new JSONObject().put("id",id).put("t",System.currentTimeMillis()).put("kind","休息");
        DailyStore.archiveLocal(context,new JSONArray().put(item));
        DailyStore.archiveLocal(context,new JSONArray().put(item));
        JSONObject watch=new JSONObject(item.toString()).put("id",UUID.randomUUID().toString()).put("imu","private").put("answer","是");
        prefs.edit().putString("journal",new JSONArray().put(watch).toString()).commit();
        JSONArray events=DailyStore.day(context,LocalDate.now().toString()).getJSONArray("events");
        assertEquals(2,events.length());
        assertFalse(events.toString().contains("private"));
        assertFalse(events.toString().contains("answer"));
    }
    @Test public void rejectsInvalidEmotion()throws Exception{
        JSONObject args=new JSONObject().put("mood","紧张").put("scene","学习").put("intensity",6);
        try{DailyStore.addEmotion(context,args);fail("invalid intensity accepted");}catch(IllegalArgumentException expected){}
        assertEquals(0,DailyStore.day(context,LocalDate.now().toString()).getJSONArray("emotions").length());
    }
}
