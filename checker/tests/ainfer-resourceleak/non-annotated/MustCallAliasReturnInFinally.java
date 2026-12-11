// Test that inference does not add @MustCallAlias to a parameter that the method returns in a
// try block whose finally block can return a different value.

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
}
