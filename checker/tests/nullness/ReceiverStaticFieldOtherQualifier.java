import java.io.IOException;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

// The receiver of a call is a static field, and an argument assigns that field through a qualifier
// that is unrelated to the receiver's qualifier.  A static field has one value, so normal
// completion of the call does not show that the receiver is non-null afterward.  The same holds
// when the invoked method assigns that field through an unrelated qualifier.
// See also ReceiverDependsOnStaticField.java.
public class ReceiverStaticFieldOtherQualifier {

  static class Base {
    static @Nullable Base f;

    @SideEffectFree
    void sefAccept(@Nullable Object o) {}

    @SideEffectsOnly("ReceiverStaticFieldOtherQualifier.B.f")
    void clearThroughOtherSubclass() {
      B.f = null;
    }

    @SideEffectFree
    void sefRead(@Nullable Object o) throws IOException {}

    // The class literal permits modification of every static field of Base.
    @SideEffectsOnly("ReceiverStaticFieldOtherQualifier.Base.class")
    static @Nullable Object clearThroughClassLiteral() {
      Base.f = null;
      return null;
    }
  }

  static class A extends Base {
    void assignThroughOtherSubclass() {
      if (this.f == null) {
        return;
      }
      this.f.sefAccept(B.f = null);
      // :: error: (dereference.of.nullable)
      this.f.toString();
    }

    void assignThroughOtherSubclassClassQualifier() {
      if (A.f == null) {
        return;
      }
      A.f.sefAccept(B.f = null);
      // :: error: (dereference.of.nullable)
      A.f.toString();
    }

    // The invoked method assigns the receiver's static field through another qualifier.
    void calleeAssignsThroughOtherSubclass() {
      // :: error: (dereference.of.nullable)
      this.f.clearThroughOtherSubclass();
      // :: error: (dereference.of.nullable)
      this.f.toString();
    }

    // The argument's effect is a class literal that names the class that declares the receiver's
    // static field, but the receiver is qualified by a subclass.
    void argumentClearsThroughClassLiteral() {
      if (A.f == null) {
        return;
      }
      A.f.sefAccept(clearThroughClassLiteral());
      // :: error: (dereference.of.nullable)
      A.f.toString();
    }

    void argumentClearsThroughClassLiteralInHandler() {
      if (A.f == null) {
        return;
      }
      try {
        A.f.sefRead(clearThroughClassLiteral());
      } catch (IOException e) {
        // :: error: (dereference.of.nullable)
        A.f.toString();
      }
    }
  }

  static class B extends Base {}
}
