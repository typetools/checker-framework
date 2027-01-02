import org.checkerframework.checker.index.qual.GTENegativeOne;
import org.checkerframework.checker.index.qual.IndexFor;
import org.checkerframework.checker.index.qual.NonNegative;
import org.checkerframework.checker.index.qual.Positive;
import org.checkerframework.common.value.qual.MinLen;

// Tests that a use of a type variable whose bound has an Index Checker annotation can be assigned,
// passed, and returned where the same type variable is expected.
public class TypeVarBoundAssignment {

  static int[] array = {1, 2, 3};

  static class Cell<T extends @NonNegative Integer> {
    T value;

    Cell(T value) {
      this.value = value;
    }

    T get() {
      return value;
    }

    void set(T newValue) {
      this.value = newValue;
    }

    void copyFrom(Cell<T> other) {
      set(other.get());
      set(other.value);
      T local = other.get();
      set(local);
    }

    void setFirst(T @MinLen(1) [] values) {
      values[0] = value;
    }
  }

  static class SubCell<T extends @NonNegative Integer> extends Cell<T> {
    SubCell(T value) {
      super(value);
    }

    @Override
    T get() {
      return super.get();
    }

    @Override
    void set(T newValue) {
      super.set(newValue);
    }
  }

  static <T extends @Positive Integer> T positive(T t) {
    return t;
  }

  static <T extends @GTENegativeOne Integer> T gteNegativeOne(T t) {
    return t;
  }

  static <T extends @IndexFor("array") Integer> T indexFor(T t) {
    return t;
  }

  static <T extends @Positive Integer> void useBound(T t) {
    @Positive Integer positive = t;
    @NonNegative int nonNegative = t;
  }

  static <T extends @NonNegative Integer> void wrongBound(T t) {
    // :: error: [assignment]
    @Positive Integer positive = t;
  }

  static <T extends @NonNegative Integer> void arrays(T[] ts) {
    T[] same = ts;
  }

  static <T extends @NonNegative Integer> T switchExpression(int i, T t) {
    return switch (i) {
      case 0 -> t;
      default -> t;
    };
  }

  @SuppressWarnings("unchecked")
  static <T extends @NonNegative Integer> T cast(Integer i) {
    // :: warning: [cast.unsafe]
    return (T) i;
  }

  static class GenericMethod {
    <T extends @NonNegative Integer> T same(T t) {
      return t;
    }

    <T extends Integer> void stricterInSubclass(T t) {}
  }

  static class SubGenericMethod extends GenericMethod {
    @Override
    <T extends @NonNegative Integer> T same(T t) {
      return t;
    }

    @Override
    // :: error: [override.type.parameter.upper]
    <T extends @NonNegative Integer> void stricterInSubclass(T t) {}
  }
}
