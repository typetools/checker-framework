import org.checkerframework.checker.tainting.qual.*;

// The polymorphic receiver of a method that a bound or super method reference refers to takes its
// qualifier from the expression before "::", not from the receiver of the functional interface
// method.
public class PolyReceiverMethodRef {

  static class Box {
    @PolyTainted Object get(@PolyTainted Box this) {
      throw new Error();
    }
  }

  interface UntaintedSupplier {
    @Untainted Object get();
  }

  interface UntaintedReceiverSupplier {
    @Untainted Object get(@Untainted UntaintedReceiverSupplier this);
  }

  void bound(@Tainted Box tainted, @Untainted Box untainted) {
    UntaintedSupplier s1 = untainted::get;
    // :: error: [methodref.return]
    UntaintedSupplier s2 = tainted::get;
    @Untainted UntaintedReceiverSupplier s3 = untainted::get;
    // :: error: [methodref.return]
    @Untainted UntaintedReceiverSupplier s4 = tainted::get;
  }

  static class SubBox extends Box {
    void untaintedSuper(@Untainted SubBox this) {
      UntaintedSupplier s = super::get;
    }

    void taintedSuper(@Tainted SubBox this) {
      // :: error: [methodref.return]
      UntaintedSupplier s = super::get;
    }
  }

  static class UntaintedReceiverBox {
    Object untaintedOnly(@Untainted UntaintedReceiverBox this) {
      throw new Error();
    }
  }

  // The receiver of "Outer.super::m" is "Outer.this", not the innermost "this".
  static class Outer extends Box {
    class Inner extends Box {
      void taintedOuter(@Tainted Outer.@Untainted Inner this) {
        UntaintedSupplier s1 = super::get;
        // :: error: [methodref.return]
        UntaintedSupplier s2 = Outer.super::get;
      }

      void untaintedOuter(@Untainted Outer.@Tainted Inner this) {
        // :: error: [methodref.return]
        UntaintedSupplier s1 = super::get;
        UntaintedSupplier s2 = Outer.super::get;
      }
    }
  }

  static class OuterR extends UntaintedReceiverBox {
    class InnerR extends UntaintedReceiverBox {
      void taintedOuter(@Tainted OuterR.@Untainted InnerR this) {
        java.util.function.Supplier<Object> s1 = super::untaintedOnly;
        // :: error: [methodref.receiver.bound]
        java.util.function.Supplier<Object> s2 = OuterR.super::untaintedOnly;
      }

      void untaintedOuter(@Untainted OuterR.@Tainted InnerR this) {
        // :: error: [methodref.receiver.bound]
        java.util.function.Supplier<Object> s1 = super::untaintedOnly;
        java.util.function.Supplier<Object> s2 = OuterR.super::untaintedOnly;
      }
    }
  }
}
