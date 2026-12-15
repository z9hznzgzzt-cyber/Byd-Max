package android.hardware;

public interface IBYDAutoListener extends android.os.IInterface {
    void onDataChanged();
    void onDataChanged(Object event);
    void onDataEventChanged(int featureId, Object value);
    void onError(int code,String text);
}
