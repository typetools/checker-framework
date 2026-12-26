import org.checkerframework.checker.nullness.qual.Nullable;

// A static field has one value, whatever the qualifier through which code accesses it, so an
// assignment through one qualifier changes the value that every other qualifier denotes.
// See also ReceiverStaticFieldOtherQualifier.java.
public class StaticFieldOtherQualifier {

  static class Base {
    static @Nullable Object f;
  }

  static class A extends Base {
    void thisQualifier() {
      if (this.f == null) {
        return;
      }
      B.f = null;
      // :: error: (dereference.of.nullable)
      this.f.toString();
    }

    void subclassQualifier() {
      if (A.f == null) {
        return;
      }
      B.f = null;
      // :: error: (dereference.of.nullable)
      A.f.toString();
    }

    void unqualified() {
      if (f == null) {
        return;
      }
      B.f = null;
      // :: error: (dereference.of.nullable)
      f.toString();
    }
  }

  static class B extends Base {}
}
