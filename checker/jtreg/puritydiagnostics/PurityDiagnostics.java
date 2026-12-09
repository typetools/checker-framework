import org.checkerframework.dataflow.qual.Deterministic;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

/**
 * Each purity diagnostic in this class is issued once, though every checker of a compound checker
 * checks purity.
 *
 * <p>The directory tests cannot detect a duplicate diagnostic, because the test framework discards
 * duplicates before comparing the diagnostics to the expected ones.
 */
public class PurityDiagnostics {

  int count;

  Object field = "";

  @Deterministic
  PurityDiagnostics() {}

  @Deterministic
  void deterministicVoid() {}

  @SideEffectFree
  @Deterministic
  Object sideEffectFreeAndDeterministic() {
    return "";
  }

  @SideEffectsOnly("this.count")
  @Pure
  Object conflict() {
    return "";
  }

  @SideEffectsOnly({})
  void empty() {}

  Object impure() {
    count++;
    return "";
  }

  @SideEffectsOnly("this.impure()")
  void impureExpression() {}

  @SideEffectsOnly("this.count")
  void incorrect() {
    field = "";
  }

  @SideEffectsOnly("this.count")
  void unknown() {
    impure();
  }

  interface SideEffectFreeSupplier {
    @SideEffectFree
    Object get();
  }

  void methodReference() {
    SideEffectFreeSupplier s = this::impure;
  }

  static class Super {
    int x;
    int y;

    @SideEffectsOnly("this.x")
    void m() {
      x++;
    }
  }

  static class Sub extends Super {
    @Override
    @SideEffectsOnly("this.y")
    void m() {
      y++;
    }
  }

  static class Box<T> {
    int taken;
    T value;

    Box(T value) {
      this.value = value;
    }

    T take() {
      taken++;
      return value;
    }
  }

  interface SideEffectFreeNumberSupplier {
    @SideEffectFree
    Number get();
  }

  // The message names a captured type variable, which each checker's type factory creates anew.
  void wildcardMethodReference(Box<? extends Number> box) {
    SideEffectFreeNumberSupplier s = box::take;
  }
}
