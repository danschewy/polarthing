package org.fieldline.logger;
import java.util.*;
/** Snapshots are replaced on the main thread. All durations in ms unless noted. */
public final class ScreenState {
    public static final String[] STREAMS={"HR","RR","HRV","ECG","ACC","PPG","PPI","GYRO","MAG"};
    public String status="Ready to connect", notice="", device="", deviceId="", firmware="", clock="Waiting for RR intervals", mqtt="Off";
    public boolean scanning,connecting,connected,demo,recording,saving,waiting,clockWarning,forward,highRate;
    // key is device id, value is a user-facing name and battery. deviceId is the focused id.
    public final Map<String,String> sensors=new LinkedHashMap<>();
    // All connected devices, one plot per sensor at this key, for live overlays.
    public final Map<String,Map<String,float[]>> byDevice=new LinkedHashMap<>();
    public boolean markerOpen, beep, sdkMode, saveData=true;
    public String folder="Private app storage", clientId="";
    public int battery=-1,hr=-1,rr=-1,markers;
    public long elapsed,rows,checked;
    // Map of id -> display name including RSSI.
    public final Map<String,String> nearby=new LinkedHashMap<>();
    // available on current sensor, selected for streaming, or actually streaming
    public final Set<String> available=new LinkedHashSet<>(), selected=new LinkedHashSet<>(), active=new LinkedHashSet<>();
    // last channel or magnitude over time, last text readout, actual stream configuration
    public final Map<String,float[]> plots=new LinkedHashMap<>();
    public final Map<String,String> values=new LinkedHashMap<>(), settings=new LinkedHashMap<>();
    // newest first, opaque key -> human description including time, duration and size
    public final Map<String,String> sessions=new LinkedHashMap<>();
    public String host="", topic="fieldline", user="";
    public int port=8883;
    public boolean keepScreenOn;

    public interface Actions {
        void scan(); // toggles foreground scan
        void connect(String id);
        void demo(); // starts explicitly synthetic live replay
        void disconnect();
        void toggle(String stream);
        void highRate(boolean max);
        void keepScreenOn(boolean keep);
        void record(); // start or stop recording
        void mark(String label);
        void share(String key);
        void export(String key); // save zip via picker
        void remove(String key); // host confirms
        void review(String key); // host shows details
        void checkRR(); // host opens standalone checker
        void broker(boolean enabled, String host, int port, String topic, String user, String password); // MQTT/TLS, in-memory
        void dismissNotice();
        void focus(String id);
        void settings(String stream); // show native SDK rate/range/resolution/channels dialog
        void beep(boolean on);
        void sdkMode(boolean on);
        void saveData(boolean on);
        void chooseFolder();
        void openFolder();
        void viewFile(); // external file viewer
        void clientId(String id);
        void exit();
    }
}
