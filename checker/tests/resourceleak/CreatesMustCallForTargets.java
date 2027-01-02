// A test that errors are correctly issued when re-assignments don't match the
// create obligation annotation on a method.

import java.io.*;
import org.checkerframework.checker.calledmethods.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

@InheritableMustCall("a")
class CreatesMustCallForTargets {
  @Owning InputStream is1;

  @CreatesMustCallFor
  // :: error: [createsmustcallfor.target.unparsable]
  // :: error: [incompatible.creates.mustcall.for]
  static void resetObj1(CreatesMustCallForTargets r) throws Exception {
    if (r.is1 == null) {
      r.is1 = new FileInputStream("foo.txt");
    }
  }

  @CreatesMustCallFor("#2")
  // :: error: [incompatible.creates.mustcall.for]
  static void resetObj2(CreatesMustCallForTargets r, CreatesMustCallForTargets other)
      throws Exception {
    if (r.is1 == null) {
      r.is1 = new FileInputStream("foo.txt");
    }
  }

  @CreatesMustCallFor("#1")
  static void resetObj3(CreatesMustCallForTargets r, CreatesMustCallForTargets other)
      throws Exception {
    if (r.is1 == null) {
      r.is1 = new FileInputStream("foo.txt");
    }
  }

  @CreatesMustCallFor
  void resetObj4(CreatesMustCallForTargets this, CreatesMustCallForTargets other) throws Exception {
    if (is1 == null) {
      is1 = new FileInputStream("foo.txt");
    }
  }

  @CreatesMustCallFor
  // :: error: [incompatible.creates.mustcall.for]
  void resetObj5(CreatesMustCallForTargets this, CreatesMustCallForTargets other) throws Exception {
    if (other.is1 == null) {
      other.is1 = new FileInputStream("foo.txt");
    }
  }

  @CreatesMustCallFor("#2")
  // :: error: [createsmustcallfor.target.unparsable]
  // :: error: [incompatible.creates.mustcall.for]
  void resetObj6(CreatesMustCallForTargets this, CreatesMustCallForTargets other) throws Exception {
    if (other.is1 == null) {
      other.is1 = new FileInputStream("foo.txt");
    }
  }

  @CreatesMustCallFor("#1")
  void resetObj7(CreatesMustCallForTargets this, CreatesMustCallForTargets other) throws Exception {
    if (other.is1 == null) {
      other.is1 = new FileInputStream("foo.txt");
    }
  }

  @EnsuresCalledMethods(value = "this.is1", methods = "close")
  void a() throws Exception {
    is1.close();
  }

  @CreatesMustCallFor("#1")
  // :: error: [creates.mustcall.for.invalid.target]
  static void testBadCreates(Object o) {}

  static class BadCreatesField {
    @Owning Object o;

    @CreatesMustCallFor("this.o")
    // :: error: [creates.mustcall.for.invalid.target]
    void badCreatesOnField() {}
  }

  @CreatesMustCallFor("#1")
  // :: error: [creates.mustcall.for.invalid.target]
  static void testPrimitiveCreates(int i) {}

  @CreatesMustCallFor("#1")
  // :: error: [creates.mustcall.for.invalid.target]
  static void testArrayCreates(FileInputStream[] streams) {}

  @CreatesMustCallFor("#1")
  // :: error: [creates.mustcall.for.invalid.target]
  static <T extends String> void testTypeVariableWithoutObligation(T value) {}

  @CreatesMustCallFor("#1")
  // :: error: [creates.mustcall.for.invalid.target]
  static <T extends @MustCall({}) Object> void testTypeVariableWithEmptyBound(T value) {}

  @CreatesMustCallFor("#1")
  static <T extends @MustCall("close") Object> void testTypeVariableWithObligation(T value) {}

  @CreatesMustCallFor("#1")
  static <T extends Closeable> void testTypeVariableWithCloseableBound(T value) {}

  @CreatesMustCallFor("#1")
  static <T extends Closeable & Comparable<T>> void testTypeVariableWithIntersectionBound(
      T value) {}

  @CreatesMustCallFor("#1")
  static <R extends Closeable, T extends R> void testTypeVariableWithTypeVariableBound(T value) {}
}
