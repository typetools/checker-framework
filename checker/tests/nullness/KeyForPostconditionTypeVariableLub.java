// Test case for the least upper bound of a value whose type is a type variable and whose maps come
// from a postcondition, and a value whose type is not a type variable.

import java.util.HashMap;
import java.util.Map;
import org.checkerframework.checker.nullness.qual.EnsuresKeyFor;
import org.checkerframework.checker.nullness.qual.KeyFor;

public class KeyForPostconditionTypeVariableLub {

  public static Map<Object, Integer> m = new HashMap<>();

  public static Map<Object, Integer> n = new HashMap<>();

  @EnsuresKeyFor(value = "#1", map = "m")
  public static void putKey(Object x) {
    m.put(x, 22);
  }

  <T extends Object> void join(T t, @KeyFor("m") Object other, boolean flag) {
    Object x;
    if (flag) {
      putKey(t);
      x = t;
    } else {
      x = other;
    }
    @KeyFor("m") Object y = x;
    // :: error: [assignment]
    @KeyFor("n") Object z = x;
  }

  <T> void joinNotPut(T t, @KeyFor("m") Object other, boolean flag) {
    Object x;
    if (flag) {
      x = t;
    } else {
      x = other;
    }
    // :: error: [assignment]
    @KeyFor("m") Object y = x;
  }
}
