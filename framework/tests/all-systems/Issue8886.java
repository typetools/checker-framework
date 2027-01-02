// Test case for https://github.com/typetools/checker-framework/issues/8886

import java.lang.invoke.MethodHandle;
import java.lang.invoke.VarHandle;
import java.util.ArrayList;
import java.util.List;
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

  // In each of the following calls, an argument is a poly expression.

  void invokeExactGenericMethodCall(MethodHandle h, String s) throws Throwable {
    h.invokeExact(List.of(s));
  }

  void invokeGenericMethodCall(MethodHandle h, String s) throws Throwable {
    h.invoke(1, List.of(s));
  }

  void invokeNestedGenericMethodCall(MethodHandle h, String s) throws Throwable {
    h.invoke(1, List.of(List.of(s)));
  }

  void invokeConditional(MethodHandle h, boolean b, String s) throws Throwable {
    h.invoke(1, b ? List.of(s) : new ArrayList<>(List.of(s)));
  }

  void varHandleSetGenericMethodCall(VarHandle h, Object o, String s) {
    h.set(o, List.of(s));
  }

  void varHandleSetReleaseDiamond(VarHandle h, Object o, List<String> list) {
    h.setRelease(o, new ArrayList<>(list));
  }
}
