// Test case for a postcondition about an expression whose type is a type variable.
// The postcondition refines the expression's type, but it does not refine it to bottom.

import org.checkerframework.checker.calledmethods.qual.CalledMethods;
import org.checkerframework.checker.calledmethods.qual.EnsuresCalledMethods;

public class EnsuresCalledMethodsTypeVariable {

  static class Foo {
    void a() {}

    void b() {}
  }

  @EnsuresCalledMethods(value = "#1", methods = "a")
  static void callA(Foo foo) {
    foo.a();
  }

  static void requiresAB(@CalledMethods({"a", "b"}) Foo foo) {}

  <T extends Foo> void typeVariable(T t) {
    callA(t);
    // :: error: argument
    requiresAB(t);
  }

  <T extends Foo> void typeVariableNoPostcondition(T t) {
    // :: error: argument
    requiresAB(t);
  }

  void noTypeVariable(Foo foo) {
    callA(foo);
    // :: error: argument
    requiresAB(foo);
  }
}
