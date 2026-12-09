// Test case for an argument that reassigns the receiver of a method invocation, as in
// "r.b(r = s)".  The method is invoked on the original value of r, but afterward r denotes the
// value of s.

import java.io.IOException;
import org.checkerframework.checker.calledmethods.qual.*;
import org.checkerframework.common.returnsreceiver.qual.*;

public class ReassignReceiverInArgument {

  static class Req {
    void b() {}

    void b(Object o) {}
  }

  static class Thrower {
    void a(Object o) throws IOException {}
  }

  static class Fluent {
    @This Fluent a() {
      return this;
    }

    @This Fluent b(Object o1, Object o2) {
      return this;
    }
  }

  static class Box {
    Req f;
  }

  static void requiresB(@CalledMethods("b") Req r) {}

  static void requiresA(@CalledMethods("a") Thrower t) {}

  static void requiresC(@CalledMethods("c") Thrower t) {}

  static void requiresNotA(@CalledMethodsPredicate("!a") Thrower t) {}

  static Object requiresA(@CalledMethods("a") Fluent f) {
    return f;
  }

  static void requiresB(@CalledMethods("b") Fluent f) {}

  void reassignReceiverInArgument(Req r, Req s) {
    // b() is called on the original r, not on s, which r refers to after the call.
    r.b(r = s);
    // :: error: [argument]
    requiresB(r);
  }

  void reassignReceiverInArgumentThenReturn(Thrower r, Thrower s) throws IOException {
    // a() is called on the original r, not on s, which r refers to after the call.
    r.a(r = s);
    // :: error: [argument]
    requiresA(r);
  }

  void reassignReceiverInArgumentThenThrow(Thrower r, Thrower s) {
    try {
      // a() is called on the original r, not on s, which r refers to after the call.
      r.a(r = s);
    } catch (IOException e) {
      // :: error: [argument]
      requiresA(r);
    }
  }

  void reassignAccumulatorReceiverThenThrow(@CalledMethods("c") Thrower r) {
    try {
      // a() is called on the original r.  The accumulator @CalledMethods("c") would say that a()
      // has not been called on r.
      r.a(r = r);
    } catch (IOException e) {
      requiresC(r);
      // :: error: [argument]
      requiresNotA(r);
    }
  }

  void reassignAccumulatorReceiverThenReturn(@CalledMethods("c") Thrower r) throws IOException {
    r.a(r = r);
    requiresC(r);
    // :: error: [argument]
    requiresNotA(r);
  }

  void reassignPredicateReceiverThenThrow(Thrower r, @CalledMethodsPredicate("c && !a") Thrower s) {
    try {
      // a() is called on the original r, which might be the same object as s.
      r.a(r = s);
    } catch (IOException e) {
      requiresC(r);
      // :: error: [argument]
      requiresNotA(r);
    }
  }

  void receiverWithArgument(Req r, Req s) {
    r.b(s);
    requiresB(r);
  }

  void assignUnrelatedLocalInArgument(Req r) {
    Object x;
    r.b(x = 5);
    requiresB(r);
    int n = 0;
    r.b(n += 1);
    requiresB(r);
  }

  void reassignReceiverInArrayIndex(Req r, Req s, Object[] arr) {
    // b() is called on the original r.  The assignment to r is in the left-hand side of the
    // assignment in the argument.
    r.b(arr[(r = s) == s ? 0 : 1] = new Object());
    // :: error: [argument]
    requiresB(r);
  }

  void reassignReceiverInLaterArgument(Fluent r, Fluent s) {
    // a() is called on r before the assignment to r is evaluated.  b() is called on the original
    // r, not on s, which r refers to after the call.
    r.a().b(requiresA(r), r = s);
    // :: error: [argument]
    requiresB(r);
  }

  void reassignFieldInAnonymousInitializer(Box h, Req s) {
    // b() is called on the original h.f.  The anonymous class's initializer assigns h.f.
    h.f.b(
        new Object() {
          {
            h.f = s;
          }
        });
    // :: error: [argument]
    requiresB(h.f);
  }

  void anonymousClassWithoutReassignment(Box h) {
    h.f.b(
        new Object() {
          int x = 1;
        });
    requiresB(h.f);
  }
}
