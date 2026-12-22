// Test that a constructor call does not discard refinements of an owning field.  A constructor
// cannot reassign an owning field of a pre-existing object, because a constructor cannot be
// annotated as @CreatesMustCallFor.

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
