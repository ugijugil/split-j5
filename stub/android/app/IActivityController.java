package android.app;

import android.content.Intent;
import android.os.Binder;
import android.os.IBinder;
import android.os.IInterface;
import android.os.RemoteException;

/** Hanya untuk kompilasi: bentuk API internal Android. Kelas aslinya sudah ada di HP dan tidak ikut masuk APK. */
public interface IActivityController extends IInterface {
    boolean activityStarting(Intent intent, String pkg) throws RemoteException;
    boolean activityResuming(String pkg) throws RemoteException;
    boolean appCrashed(String process, int pid, String shortMsg, String longMsg, long time, String stack) throws RemoteException;
    int appEarlyNotResponding(String process, int pid, String annotation) throws RemoteException;
    int appNotResponding(String process, int pid, String stats) throws RemoteException;
    int systemNotResponding(String msg) throws RemoteException;

    abstract class Stub extends Binder implements IActivityController {
        @Override public IBinder asBinder() { return this; }
    }
}
