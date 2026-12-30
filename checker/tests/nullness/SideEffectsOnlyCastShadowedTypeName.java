// The type of a cast in an expression of an annotation names a type, even if a field of the same
// name is in scope.  The type may be an inherited member class.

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

  static class Base {
    // A nested class whose simple name is that of a class in java.lang.
    static class String {}
  }

  static class InheritingHolder extends Base {
    Box box = new Box();

    @Pure
    Box lookup(@Nullable String key) {
      return box;
    }

    // `String` names the inherited class `Base.String`, not `java.lang.String`.
    @SideEffectsOnly("this.lookup((String) null)")
    void clearLookupNull() {
      lookup((String) null).content = null;
    }

    @SideEffectsOnly("this.lookup((InheritingHolder.String) null)")
    void clearLookupNullQualified() {
      lookup((InheritingHolder.String) null).content = null;
    }
  }

  static class PrivateBase {
    private static class String {}
  }

  static class NonInheritingHolder extends PrivateBase {
    Box box = new Box();

    @Pure
    Box lookup(java.lang.@Nullable String key) {
      return box;
    }

    // `String` names `java.lang.String`, because a private class is not inherited.
    @SideEffectsOnly("this.lookup((String) null)")
    void clearLookupNull() {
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
