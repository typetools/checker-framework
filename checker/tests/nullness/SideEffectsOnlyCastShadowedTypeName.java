// The type of a cast in an expression of an annotation names a type, even if a field of the same
// name is in scope.

import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class SideEffectsOnlyCastShadowedTypeName {

  static class Box {
    @Nullable Object content;
  }

  static class Holder {
    // A field whose name is the simple name of a class.
    Object String = new Object();

    Box box = new Box();

    @Pure
    Box lookup(@Nullable String key) {
      return box;
    }

    @SideEffectsOnly("this.lookup((String) null)")
    void clearLookupNull() {
      lookup((String) null).content = null;
    }

    @SideEffectsOnly("this.lookup((java.lang.String) null)")
    void clearLookupNullQualified() {
      lookup((java.lang.String) null).content = null;
    }
  }

  static class Caller {
    void callee(Holder h) {
      h.box.content = new Object();
      h.clearLookupNull();
      // :: error: (dereference.of.nullable)
      h.box.content.toString();
    }

    void calleeQualified(Holder h) {
      h.box.content = new Object();
      h.clearLookupNullQualified();
      // :: error: (dereference.of.nullable)
      h.box.content.toString();
    }
  }
}
