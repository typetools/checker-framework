// Test that purity checking accounts for the implicit call to `close()` at the end of a
// try-with-resources statement.

import org.checkerframework.dataflow.qual.Deterministic;
import org.checkerframework.dataflow.qual.SideEffectFree;

public class PurityTryWithResources {

  static int count = 0;

  static class ImpureResource implements AutoCloseable {
    @SideEffectFree
    ImpureResource() {}

    @Override
    public void close() {
      count++;
    }
  }

  static class FreeResource implements AutoCloseable {
    @SideEffectFree
    FreeResource() {}

    @Override
    @SideEffectFree
    public void close() {}
  }

  /** Inherits {@code close()}, and thus its purity. */
  static class FreeSubResource extends FreeResource {
    @SideEffectFree
    FreeSubResource() {}
  }

  interface Plain {
    String get();
  }

  interface Free {
    @SideEffectFree
    Object get();
  }

  // Methods

  @SideEffectFree
  void impureVariable() {
    // :: error: [purity.call]
    try (ImpureResource r = new ImpureResource()) {}
  }

  @SideEffectFree
  void impureExpression(ImpureResource r) {
    // :: error: [purity.call]
    try (r) {}
  }

  @SideEffectFree
  <T extends ImpureResource> void impureTypeVariable(T r) {
    // :: error: [purity.call]
    try (r) {}
  }

  @SideEffectFree
  void secondResourceIsImpure(FreeResource r1, ImpureResource r2) {
    try (r1;
        // :: error: [purity.call]
        r2) {}
  }

  @SideEffectFree
  void free(FreeResource r1, FreeSubResource r2) {
    try (r1;
        r2;
        FreeResource r3 = new FreeResource()) {}
  }

  // `close()` returns no value, so calling it does not make a method nondeterministic.
  @Deterministic
  int deterministic(ImpureResource r) {
    try (r) {}
    return 0;
  }

  void unannotated(ImpureResource r) {
    try (r) {}
  }

  // A functional-interface parameter holds code that every caller of a side-effect-free method was
  // required to check, so the implicit call to `close()` is permitted, as an explicit call is.

  @FunctionalInterface
  interface Closer extends AutoCloseable {
    @Override
    void close();
  }

  @SideEffectFree
  void functionalParameter(Closer r) {
    try (r) {}
    r.close();
  }

  void functionalParameterCallers() {
    functionalParameter(() -> {});
    // :: error: [purity.assign.field] :: error: [purity.functional.argument]
    functionalParameter(() -> count++);
  }

  @SideEffectFree
  void functionalLocalVariable(Closer r) {
    // Only the parameter itself is known to hold the value that the caller supplied.
    // :: error: [purity.call]
    try (Closer r2 = r) {}
  }

  Closer closerField = () -> {};

  @SideEffectFree
  void functionalField() {
    final Closer local = closerField;
    // :: error: [purity.call]
    try (local) {}
  }

  // The enclosing method makes no promise about its parameter.
  void functionalParameterOfUnannotated(Closer r) {
    Free f =
        () -> {
          // :: error: [purity.call]
          try (r) {}
          return "";
        };
  }

  // Lambdas

  void lambdas(ImpureResource impure, FreeResource free) {
    Free f1 =
        () -> {
          // :: error: [purity.call]
          try (impure) {}
          return "";
        };
    Free f2 =
        (Plain & Free)
            () -> {
              // :: error: [purity.call]
              try (impure) {}
              return "";
            };
    Free f3 =
        (Plain & Free)
            () -> {
              try (free) {}
              return "";
            };
    Plain p =
        () -> {
          try (impure) {}
          return "";
        };
  }
}
