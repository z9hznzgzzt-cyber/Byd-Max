package android.hardware;

public interface IBYDAutoListener {
    void onDataChanged(Object event);
    void onDataEventChanged(int featureId, Object value);
    void onError(int code,String text);
}
