import org.checkerframework.checker.tainting.qual.*;

// The polymorphic receiver of a method that a bound or super method reference refers to takes its
// qualifier from the expression before "::", not from the receiver of the functional interface
// method.  The polymorphic receiver of an inner class constructor takes its qualifier from the
// enclosing instance.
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

  static class GenericBox<T> {
    T value() {
      throw new Error();
    }

    @PolyTainted Object poly(GenericBox<@PolyTainted T> this) {
      throw new Error();
    }
  }

  // The type arguments of the type of "Outer.super" come from the supertype of the outer class,
  // even if the inner class is also a subtype of the generic class.
  static class TaintedOuterG extends GenericBox<@Tainted String> {
    class InnerG extends GenericBox<@Untainted String> {
      void test() {
        UntaintedSupplier s1 = super::poly;
        // :: error: [methodref.return]
        UntaintedSupplier s2 = TaintedOuterG.super::poly;
        UntaintedSupplier s3 = InnerG.super::poly;
        // :: error: [methodref.return]
        UntaintedSupplier s4 = TaintedOuterG.super::value;
        // :: error: [assignment]
        @Untainted String v1 = TaintedOuterG.super.value();
        @Untainted String v2 = InnerG.super.value();
      }
    }
  }

  static class UntaintedOuterG extends GenericBox<@Untainted String> {
    class InnerG extends GenericBox<@Tainted String> {
      void test() {
        // :: error: [methodref.return]
        UntaintedSupplier s1 = super::poly;
        UntaintedSupplier s2 = UntaintedOuterG.super::poly;
        // :: error: [methodref.return]
        UntaintedSupplier s3 = InnerG.super::poly;
        UntaintedSupplier s4 = UntaintedOuterG.super::value;
        @Untainted String v1 = UntaintedOuterG.super.value();
        // :: error: [assignment]
        @Untainted String v2 = InnerG.super.value();
      }
    }
  }

  static class Enclosing {
    class In {
      In(@PolyTainted Enclosing Enclosing.this) {}
    }

    class PolyResult {
      @PolyTainted PolyResult(@PolyTainted Enclosing Enclosing.this) {}
    }

    interface UntaintedReceiverInSupplier {
      In get(@Untainted UntaintedReceiverInSupplier this);
    }

    interface UntaintedResultSupplier {
      @Untainted PolyResult get();
    }

    void taintedThis(@Tainted Enclosing this) {
      java.util.function.Supplier<In> s1 = In::new;
      @Untainted UntaintedReceiverInSupplier s2 = In::new;
      // :: error: [methodref.return]
      UntaintedResultSupplier s3 = PolyResult::new;
    }

    void untaintedThis(@Untainted Enclosing this) {
      java.util.function.Supplier<In> s1 = In::new;
      UntaintedResultSupplier s2 = PolyResult::new;
    }

    // The enclosing instance is "Enclosing.this", not the innermost "this".
    class Nested {
      void taintedOuter(@Tainted Enclosing.@Untainted Nested this) {
        // :: error: [methodref.return]
        UntaintedResultSupplier s = PolyResult::new;
      }

      void untaintedOuter(@Untainted Enclosing.@Tainted Nested this) {
        UntaintedResultSupplier s = PolyResult::new;
      }
    }
  }

  static class SubEnclosing extends Enclosing {
    void taintedSub(@Tainted SubEnclosing this) {
      // :: error: [methodref.return]
      UntaintedResultSupplier s = PolyResult::new;
    }

    void untaintedSub(@Untainted SubEnclosing this) {
      UntaintedResultSupplier s = PolyResult::new;
    }
  }
}
