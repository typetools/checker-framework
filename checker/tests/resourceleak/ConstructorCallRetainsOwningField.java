// Test that a constructor call does not discard refinements of an owning field, unless the
// constructor might reassign the field.  Usually, a constructor cannot reassign an owning field of
// a
// pre-existing object, because a constructor cannot be annotated as @CreatesMustCallFor.

import java.io.*;
import org.checkerframework.checker.calledmethods.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

@InheritableMustCall("close")
class ConstructorCallRetainsOwningField {

  @Owning Writer out;

  ConstructorCallRetainsOwningField() {}

  /** Has a default constructor, which has no purity annotation. */
  static class Unannotated {}

  static void impure() {}

  @CreatesMustCallFor("this")
  void assignIfNull(File f) throws IOException {
    if (out == null) {
      out = new BufferedWriter(new FileWriter(f));
    }
  }

  @CreatesMustCallFor("this")
  void assignIfNullViaLocal(File f) throws IOException {
    if (out == null) {
      Writer w = new FileWriter(f);
      out = w;
    }
  }

  @CreatesMustCallFor("this")
  void closeAndReassign(File f) throws IOException {
    out.close();
    out = new BufferedWriter(new FileWriter(f));
  }

  @CreatesMustCallFor("this")
  void methodCallDiscards(File f) throws IOException {
    if (out == null) {
      impure();
      // :: error: [required.method.not.called]
      out = new FileWriter(f);
    }
  }

  // The instance initializer of an anonymous class can assign an owning field.
  @CreatesMustCallFor("this")
  void anonymousClassInitializer(File f) throws IOException {
    if (out == null) {
      new Object() {
        {
          out = new FileWriter(f);
        }
      };
      // :: error: [required.method.not.called]
      out = new FileWriter(f);
    }
  }

  @EnsuresCalledMethods(value = "this.out", methods = "close")
  void close() throws IOException {
    out.close();
    new Unannotated();
  }
}

class ConstructorReassignsOwningField {
  // :: error: [missing.creates.mustcall.for]
  ConstructorReassignsOwningField(ConstructorCallRetainsOwningField c, File f) throws IOException {
    // :: error: [required.method.not.called]
    c.out = new FileWriter(f);
  }
}

class ReceiverMightChange {
  ConstructorCallRetainsOwningField c;

  ReceiverMightChange(ConstructorCallRetainsOwningField c) {
    this.c = c;
  }

  /** Its constructor has a side effect. */
  static class Reassigner {
    Reassigner(ReceiverMightChange r, ConstructorCallRetainsOwningField c2) {
      r.c = c2;
    }
  }

  @EnsuresCalledMethods(value = "#1.c.out", methods = "close")
  // :: error: [contracts.postcondition]
  static void test(ReceiverMightChange r, ConstructorCallRetainsOwningField c2) throws IOException {
    r.c.out.close();
    new Reassigner(r, c2);
  }
}

/** Its constructor takes ownership of its argument, and assigns an owning field of the argument. */
@InheritableMustCall("close")
class TakesOwnership {
  final @Owning ConstructorCallRetainsOwningField held;

  TakesOwnership(@Owning ConstructorCallRetainsOwningField c, File f) throws IOException {
    if (c.out == null) {
      c.out = new FileWriter(f);
    }
    this.held = c;
  }

  @EnsuresCalledMethods(value = "this.held", methods = "close")
  void close() throws IOException {
    held.close();
  }

  @CreatesMustCallFor("#1")
  static void test(ConstructorCallRetainsOwningField c, File f) throws IOException {
    if (c.out == null) {
      TakesOwnership t = new TakesOwnership(c, f);
      try {
        // :: error: [required.method.not.called]
        c.out = new FileWriter(f);
      } finally {
        t.close();
      }
    }
  }
}

@InheritableMustCall("close")
class TakesOwnershipOfWriter {
  final @Owning FileWriter writer;

  TakesOwnershipOfWriter(@Owning FileWriter writer) {
    this.writer = writer;
  }

  @EnsuresCalledMethods(value = "this.writer", methods = "close")
  void close() throws IOException {
    writer.close();
  }
}

/** Calls a constructor that takes ownership of an object that cannot be `this`. */
@InheritableMustCall("close")
class OwnershipOfUnrelatedObject {
  @Owning TakesOwnershipOfWriter t;

  @CreatesMustCallFor("this")
  void assignIfNull(File f) throws IOException {
    if (t == null) {
      t = new TakesOwnershipOfWriter(new FileWriter(f));
    }
  }

  @EnsuresCalledMethods(value = "this.t", methods = "close")
  void close() throws IOException {
    t.close();
  }
}

@InheritableMustCall({"a", "b"})
class TwoMethods {
  void a() {}

  void b() {}
}

/** The postcondition of a constructor adds to what is known about an owning field. */
@InheritableMustCall("close")
class ConstructorPostcondition {
  @Owning TwoMethods res;

  static class CallsB {
    @EnsuresCalledMethods(value = "#1.res", methods = "b")
    CallsB(ConstructorPostcondition c) {
      c.res.b();
    }
  }

  @EnsuresCalledMethods(
      value = "this.res",
      methods = {"a", "b"})
  void close() {
    res.a();
    new CallsB(this);
  }
}
