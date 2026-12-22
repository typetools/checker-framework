// Test case for the least upper bound of a value whose type is a type variable and whose
// accumulated values come from a postcondition, and a value whose type is not a type variable.

import org.checkerframework.checker.calledmethods.qual.CalledMethods;
import org.checkerframework.checker.calledmethods.qual.EnsuresCalledMethods;

public class EnsuresCalledMethodsTypeVariableLub {

  static class Foo {
    void a() {}

    void b() {}
  }

  @EnsuresCalledMethods(value = "#1", methods = "a")
  static void callA(Foo foo) {
    foo.a();
  }

  static void requiresA(@CalledMethods("a") Foo foo) {}

  static void requiresAB(@CalledMethods({"a", "b"}) Foo foo) {}

  <T extends Foo> void join(T t, @CalledMethods("a") Foo ready, boolean flag) {
    Foo x;
    if (flag) {
      callA(t);
      x = t;
    } else {
      x = ready;
    }
    requiresA(x);
    // :: error: argument
    requiresAB(x);
  }

  <T extends Foo> void joinNotCalled(T t, @CalledMethods("a") Foo ready, boolean flag) {
    Foo x;
    if (flag) {
      x = t;
    } else {
      x = ready;
    }
    // :: error: argument
    requiresA(x);
  }
}
