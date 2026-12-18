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

  static class Ensurer {
    void a() {}

    @EnsuresCalledMethods(value = "this", methods = "a")
    void b(Object o) {
      a();
    }

    @EnsuresCalledMethodsOnException(value = "this", methods = "a")
    void c(Object o) throws IOException {
      a();
      throw new IOException();
    }
  }

  @EnsuresCalledMethods(value = "#1", methods = "a")
  static void ensureA(Ensurer x, Object y) {
    x.a();
  }

  static Req staticReq;

  static class Box {
    Req f;
    Req g;
    int count;
  }

  static void requiresB(@CalledMethods("b") Req r) {}

  static void requiresA(@CalledMethods("a") Thrower t) {}

  static void requiresC(@CalledMethods("c") Thrower t) {}

  static void requiresNotA(@CalledMethodsPredicate("!a") Thrower t) {}

  static Object requiresA(@CalledMethods("a") Fluent f) {
    return f;
  }

  static void requiresB(@CalledMethods("b") Fluent f) {}

  static void requiresA(@CalledMethods("a") Ensurer e) {}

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

  // The predicate "!a" means that a() has not definitely been called (see the manual).  After
  // "r.a(r = s)", a() has not definitely been called on the object that r denotes, even though
  // that object might be the original r.

  void reassignAccumulatorReceiverThenThrow(
      @CalledMethods("c") Thrower r, @CalledMethods("c") Thrower s) {
    try {
      r.a(r = s);
    } catch (IOException e) {
      requiresC(r);
      requiresNotA(r);
    }
  }

  void reassignAccumulatorReceiverThenReturn(
      @CalledMethods("c") Thrower r, @CalledMethods("c") Thrower s) throws IOException {
    r.a(r = s);
    requiresC(r);
    requiresNotA(r);
  }

  // Assigning a local variable to itself does not change which object it denotes.

  void selfAssignReceiverThenThrow(@CalledMethods("c") Thrower r) {
    try {
      r.a(r = r);
    } catch (IOException e) {
      requiresC(r);
      requiresA(r);
      // :: error: [argument]
      requiresNotA(r);
    }
  }

  void selfAssignReceiverThenReturn(@CalledMethods("c") Thrower r) throws IOException {
    r.a(r = r);
    requiresC(r);
    requiresA(r);
    // :: error: [argument]
    requiresNotA(r);
  }

  void selfAssignUnannotatedReceiver(Thrower r) throws IOException {
    r.a((r = (r)));
    requiresA(r);
    // :: error: [argument]
    requiresNotA(r);
  }

  void reassignPredicateReceiverThenThrow(Thrower r, @CalledMethodsPredicate("!a") Thrower s) {
    try {
      // a() is called on the original r, which might or might not be the same object as s.
      r.a(r = s);
    } catch (IOException e) {
      requiresNotA(r);
    }
  }

  void callAgainAfterReassignment(Req r, Req s) {
    r.b(r = s);
    // b() is called on s, which r denotes.
    r.b();
    requiresB(r);
  }

  void reassignInLoop(@CalledMethods("c") Thrower r, @CalledMethods("c") Thrower s, boolean cond)
      throws IOException {
    while (cond) {
      r.a(r = s);
    }
    requiresC(r);
  }

  void receiverWithArgument(Req r, Req s) {
    r.b(s);
    requiresB(r);
  }

  void assignUnrelatedLocalInArgument(Req r, Req s) {
    Object x;
    r.b(x = 5);
    requiresB(r);
    int n = 0;
    s.b(n += 1);
    requiresB(s);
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

  void reassignFieldInArgument(Box h, Box k, Req s) {
    // b() is called on the original h.f.  k might be the same object as h.
    h.f.b(k.f = s);
    // :: error: [argument]
    requiresB(h.f);
  }

  void assignOtherFieldInArgument(Box h, Req s, Object[] arr) {
    // Assigning a different field or an array element does not change the value of h.f.
    h.f.b(h.count++);
    requiresB(h.f);
    h.f.b(h.g = s);
    requiresB(h.f);
    h.f.b(arr[0] = s);
    requiresB(h.f);
  }

  void anonymousClassWithoutReassignment(Box h) {
    h.f.b(
        new Object() {
          int x = 1;
        });
    requiresB(h.f);
  }

  void reassignStaticFieldInStaticInitializer() {
    // b() is called on the original staticReq.  The anonymous class's static initializer, which
    // runs when the class is first instantiated, assigns staticReq.
    staticReq.b(
        new Object() {
          static {
            staticReq = new Req();
          }
        });
    // :: error: [argument]
    requiresB(staticReq);
  }

  void localClassInAnonymousInitializer(Box h, Req s) {
    // The method of the local class is not invoked, so h.f is not reassigned.
    h.f.b(
        new Object() {
          {
            class C {
              void unused() {
                h.f = s;
              }
            }
          }
        });
    requiresB(h.f);
  }

  @org.checkerframework.dataflow.qual.Pure
  static Req getStaticReq() {
    return staticReq;
  }

  void reassignFieldReadByStaticMethod(Req s) {
    // b() is called on the original value of getStaticReq(), which the assignment changes.
    getStaticReq().b(staticReq = s);
    // :: error: [argument]
    requiresB(getStaticReq());
  }

  void assignLocalWithStaticMethodReceiver() {
    // Assigning a local variable does not change the value of getStaticReq().
    Object x;
    getStaticReq().b(x = 5);
    requiresB(getStaticReq());
  }

  // A postcondition of the invoked method describes the original object, not the one that an
  // argument assigns to the receiver or to another argument.

  void reassignReceiverWithPostcondition(Ensurer r, Ensurer s) {
    r.b(r = s);
    // :: error: [argument]
    requiresA(r);
  }

  void receiverWithPostcondition(Ensurer r, Ensurer s) {
    r.b(s);
    requiresA(r);
  }

  void reassignReceiverWithExceptionalPostcondition(Ensurer r, Ensurer s) {
    try {
      r.c(r = s);
    } catch (IOException e) {
      // :: error: [argument]
      requiresA(r);
    }
  }

  void receiverWithExceptionalPostcondition(Ensurer r, Ensurer s) {
    try {
      r.c(s);
    } catch (IOException e) {
      requiresA(r);
    }
  }

  void reassignArgumentWithPostcondition(Ensurer r, Ensurer s) {
    ensureA(r, r = s);
    // :: error: [argument]
    requiresA(r);
  }

  void argumentWithPostcondition(Ensurer r, Object x) {
    ensureA(r, x);
    requiresA(r);
  }

  @EnsuresCalledMethods(value = "#2", methods = "a")
  static void ensureA2(Object x, Ensurer y) {
    y.a();
  }

  void reassignBeforeArgumentWithPostcondition(Ensurer r, Ensurer s) {
    // The second argument is evaluated after the assignment, so the postcondition describes the
    // object that r denotes after the call.
    ensureA2(r = s, r);
    requiresA(r);
  }

  static class Holder {
    Ensurer f;

    @EnsuresCalledMethods(value = "this.f", methods = "a")
    void b(Object o) {
      f.a();
    }

    @EnsuresCalledMethods(value = "this.f", methods = "a")
    void b(Object o1, Object o2, Object o3) {
      f.a();
    }
  }

  void reassignUnrelatedArgumentWithFieldPostcondition(Holder h, Ensurer s, Object r, Object t) {
    // The postcondition is about h.f, and it does not refer to the second argument, r, which the
    // third argument reassigns.
    h.b(h.f = s, r, r = t);
    requiresA(h.f);
  }

  void assignReceiverFieldWithFieldPostcondition(Holder h, Ensurer s) {
    // The postcondition describes h.f when b() returns, after the assignment to h.f.
    h.b(h.f = s);
    requiresA(h.f);
  }

  void reassignFieldArgumentWithFieldPostcondition(Holder h, Ensurer s) {
    // The postcondition is about this.f, which describes h.f when b() returns, after the
    // assignment to h.f.  It does not refer to the first argument, whose value is the original h.f,
    // even though that argument is the same expression.
    h.b(h.f, h.f = s, null);
    requiresA(h.f);
  }

  void reassignReceiverWithFieldPostcondition(Holder h, Holder k, Ensurer s) {
    // The postcondition describes the f field of the original h, not of k.
    h.b(h = k);
    // :: error: [argument]
    requiresA(h.f);
  }

  void reassignFieldReceiverWithPostcondition(Box2 h, Ensurer s) {
    // The postcondition describes the original h.f, not s.
    h.f.b(h.f = s);
    // :: error: [argument]
    requiresA(h.f);
  }

  static class Box2 {
    Ensurer f;
  }

  static class StaticHolder {
    static Ensurer f;
  }

  @SuppressWarnings("static") // static field accessed through an instance
  void reassignStaticFieldArgumentWithPostcondition(StaticHolder h, Ensurer s) {
    // The postcondition describes the original h.f, which is StaticHolder.f, not s.
    ensureA(h.f, h.f = s);
    // :: error: [argument]
    requiresA(h.f);
  }

  void reassignStaticFieldArgumentWithPostconditionQualified(Ensurer s) {
    // The postcondition describes the original StaticHolder.f, not s.
    ensureA(StaticHolder.f, StaticHolder.f = s);
    // :: error: [argument]
    requiresA(StaticHolder.f);
  }

  void annotatedCastInArgument(Req r, Object o) {
    // The annotation in the cast is not evaluated; its element-value pair is not an assignment.
    r.b((@CalledMethods({}) Object) o);
    requiresB(r);
  }
}
