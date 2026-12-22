// Test case for https://github.com/typetools/checker-framework/issues/8886

import java.lang.invoke.MethodHandle;
import java.lang.invoke.VarHandle;
import org.checkerframework.checker.nullness.qual.Nullable;

public class Issue8886 {
  void invokeExactPrimitive(MethodHandle h, long size) throws Throwable {
    h.invokeExact(size);
  }

  long invokeExactPrimitiveWithCast(MethodHandle h, long size) throws Throwable {
    return (long) h.invokeExact(size);
  }

  void invokeExactBoxed(MethodHandle h, Long size) throws Throwable {
    h.invokeExact(size);
  }

  void invokeExactReference(MethodHandle h, String s) throws Throwable {
    h.invokeExact(s);
  }

  void invokeExactObjectArray(MethodHandle h, Object[] a) throws Throwable {
    h.invokeExact(a);
  }

  void invokeExactPrimitiveArray(MethodHandle h, int[] a) throws Throwable {
    h.invokeExact(a);
  }

  void invokeExactStringArray(MethodHandle h, String[] a) throws Throwable {
    h.invokeExact(a);
  }

  void invokeExactNullableStringArray(MethodHandle h, @Nullable String[] a) throws Throwable {
    h.invokeExact(a);
  }

  void invokeExactNullableObjectArray(MethodHandle h, @Nullable Object[] a) throws Throwable {
    h.invokeExact(a);
  }

  int invokeExactArrayLength(MethodHandle h, Object[] a) throws Throwable {
    h.invokeExact(a);
    return a.length;
  }

  void invokeExactObjectAndArray(MethodHandle h, Object o, Object[] a) throws Throwable {
    h.invokeExact(o, a);
  }

  void invokeExactNoArguments(MethodHandle h) throws Throwable {
    h.invokeExact();
  }

  void invokeExactTwoPrimitives(MethodHandle h, int i, long l) throws Throwable {
    h.invokeExact(i, l);
  }

  void invokePrimitive(MethodHandle h, long size) throws Throwable {
    h.invoke(size);
  }

  void varHandleSetPrimitive(VarHandle h, long value) {
    h.set(value);
  }

  long varHandleGetPrimitive(VarHandle h, int[] array, int index) {
    return (long) h.get(array, index);
  }

  boolean varHandleCompareAndSetPrimitive(VarHandle h, int expected, int newValue) {
    return h.compareAndSet(expected, newValue);
  }
}
