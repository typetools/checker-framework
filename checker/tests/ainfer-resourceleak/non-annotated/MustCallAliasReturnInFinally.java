// Test that inference does not add @MustCallAlias to a parameter that the method returns in a
// try block whose finally block can return a different value.

import java.io.IOException;
import org.checkerframework.checker.mustcall.qual.*;

class MustCallAliasReturnInFinally {

  @InheritableMustCall("a")
  static class Foo {
    void a() {}
  }

  @NotOwning Foo field;

  boolean choice() {
    return true;
  }

  Foo returnParamOrField(Foo p) {
    try {
      return p;
    } finally {
      if (choice()) {
        return field;
      }
    }
  }

  void mayThrow() throws IOException {}

  // The inference does not visit the return statement in the catch block, because it follows only
  // non-exceptional successors.  The finally block can discard the value of that return statement.
  Foo returnParamInCatch(Foo p) {
    try {
      mayThrow();
    } catch (IOException e) {
      return p;
    } finally {
      if (choice()) {
        return p;
      }
    }
    return p;
  }
}
