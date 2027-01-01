import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.checkerframework.checker.index.qual.NonNegative;
import org.checkerframework.checker.index.qual.Positive;
import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.IntVal;
import org.checkerframework.common.value.qual.StringVal;

// Tests that the checker checks an assignment, an argument, and a returned value whose type is a
// type variable that has no annotation of its own.
public class TypeVariableAssignment {

  interface Box<T extends @IntRange(from = 0, to = 100) Integer> {
    T get();
  }

  void takesOne(@IntVal(1) Integer i) {}

  <T extends Integer> void unannotatedBound(T t) {
    // :: error: [assignment]
    @IntVal(1) Integer boxed = t;
    // :: error: [assignment]
    @IntVal(1) int unboxed = t;
    // :: error: [argument]
    takesOne(t);
  }

  <T extends Integer> @IntVal(1) Integer returned(T t) {
    // :: error: [return]
    return t;
  }

  <T extends @IntVal(1) Integer> void annotatedBound(T t) {
    @IntVal(1) Integer boxed = t;
    @IntVal(1) int unboxed = t;
    T same = t;
    takesOne(t);
    // :: error: [assignment]
    @IntVal(2) Integer wrong = t;
  }

  <T extends @StringVal("a") String> void stringBound(T t) {
    @StringVal("a") String a = t;
    // :: error: [assignment]
    @StringVal("b") String b = t;
  }

  void capturedTypeVariable(Box<? extends @IntRange(from = 50, to = 200) Integer> box) {
    @IntRange(from = 50, to = 100) Integer i = box.get();
    // :: error: [assignment]
    @IntVal(42) Integer wrong = box.get();
  }

  // The Constant Value Checker treats `@NonNegative` and `@Positive` as int ranges.
  static class IndexAnnotationBound<T extends @NonNegative Integer> {
    T value;

    IndexAnnotationBound(T value) {
      this.value = value;
    }

    T get() {
      return value;
    }

    void set(T newValue) {
      this.value = newValue;
    }

    void copyFrom(IndexAnnotationBound<T> other) {
      set(other.get());
    }

    T increment(T t) {
      ++t;
      t++;
      T prefix = ++t;
      T postfix = (t++);
      set(--t);
      return t--;
    }

    void postfixValue(T t) {
      @IntRange(from = 0) int v = t++;
      @IntRange(from = 0) Integer w = t--;
      // :: error: [assignment]
      @IntRange(from = 1) int wrong = t++;
    }

    T switchExpression(int i, T t) {
      T local =
          switch (i) {
            case 0 -> t;
            default -> value;
          };
      return switch (i) {
        case 0 -> t;
        default -> {
          yield local;
        }
      };
    }

    @SuppressWarnings("unchecked")
    T cast(Integer i) {
      // The Lower Bound Checker, not the Constant Value Checker, issues a warning.
      return (T) i;
    }

    void castToSameTypeVariable(T t) {
      T same = (T) t;
      T incremented = (T) (++t);
      T local = t;
      local++;
      T fromLocal = (T) local;
    }

    void assignArray(T[] ts) {
      T[] same = ts;
    }

    <U extends @Positive Integer> U identity(U u) {
      @IntRange(from = 1) Integer positive = u;
      // :: error: [assignment]
      @IntRange(from = 2) Integer wrong = u;
      return u;
    }
  }

  // Every `char` is between 0 and 65535.
  <C extends Character> C characterBound(C c, Character boxed) {
    @IntRange(from = 0) int fromTypeVariable = c;
    @IntRange(from = 0, to = 65535) int fromBoxed = boxed;
    // :: error: [assignment]
    @IntRange(from = 1) int wrongFromTypeVariable = c;
    // :: error: [assignment]
    @IntRange(from = 1) int wrongFromBoxed = boxed;
    Character supertype = c;
    Object object = boxed;
    C same = c;
    return c;
  }

  // Checking the type argument `Character` against its bound does not change the type argument.
  Map<Character, String> characterTypeArgumentField = new HashMap<>();

  void characterTypeArgument(char c) {
    List<Character> diamond = new ArrayList<>();
    diamond.add(c);
    List<Character> explicit = new ArrayList<Character>();
    List<Character> copy = diamond;
    // :: error: [assignment]
    List<@IntRange(from = 0, to = 65535) Character> wrong = diamond;
  }

  <E extends Enum<E>> E enumValueOf(Class<E> c, String s, boolean b) {
    E local = Enum.valueOf(c, "A");
    if (b) {
      return local;
    }
    return b ? Enum.valueOf(c, "A") : Enum.valueOf(c, s);
  }

  enum Letter {
    A,
    B
  }

  void enumValueOfConcrete() {
    @StringVal("A") Letter a = Enum.valueOf(Letter.class, "A");
    // :: error: [assignment]
    @StringVal("B") Letter b = Enum.valueOf(Letter.class, "A");
  }

  // The rest of this file tests the type of an expression that modifies a variable whose type is a
  // type variable.

  <T extends Integer> void increment(@IntVal(1) T one) {
    @IntVal({1, 2, 3}) T t = one;
    @IntVal(1) int postfix = t++;
    @IntVal(3) T prefix = ++t;
    @IntVal(3) Integer postfixDecrement = t--;
    @IntVal(1) int prefixDecrement = --t;
    // :: error: [assignment]
    @IntVal(2) int wrong = t++;
    // :: error: [assignment]
    @IntVal(2) int wrong2 = ++t;
  }

  <T extends Integer> void incrementOutOfRange(@IntVal(3) T three) {
    @IntVal({1, 2, 3}) T t = three;
    // :: error: [unary.increment]
    ++t;
  }

  <T extends Integer> T incrementUnannotated(T t) {
    ++t;
    t++;
    return t++;
  }

  // `+=` on strings is the only compound assignment that Java permits on a type variable.
  @SuppressWarnings("unchecked") // `t += "b"` implicitly casts the result to T
  <T extends String> void compoundAssignment(@StringVal("a") T a) {
    // The checker treats `a` as possibly null, so `a + "b"` might be "nullb".
    @StringVal({"a", "ab", "nullb"}) T t = a;
    @StringVal({"ab", "nullb"}) String result = t += "b";
    t = a;
    t += "b";
    @StringVal({"ab", "nullb"}) String refined = t;
    t = a;
    // :: error: [assignment]
    @StringVal("a") String wrong = t += "b";
    // :: error: [compound.assignment]
    t += "c";
  }

  @SuppressWarnings("unchecked") // `t += "b"` implicitly casts the result to T
  <T extends String> T compoundAssignmentUnannotated(T t) {
    t += "b";
    return t += "b";
  }

  // A caller can instantiate `T` as `@IntVal(1) Integer`, so `x + 1` is not necessarily a `T`.
  <T extends Integer> T returnIncremented(T x) {
    T y = ++x;
    // :: error: [return]
    return y;
  }

  <T extends Integer> void nestedAssignment(@IntVal(1) T one) {
    T t;
    @IntVal(1) T x = t = one;
    @IntVal(1) Integer y = (t = one);
    @IntVal(1) int z = t = one;
    // :: error: [assignment]
    @IntVal(2) int wrong = t = one;
  }

  <T> T nestedAssignmentUnannotated(T param) {
    T t;
    T u;
    u = t = param;
    return t = u;
  }

  <T> T returnNestedAssignment(@IntVal(1) T one) {
    T t;
    // `@IntVal(1) T` is not a subtype of `T`, because `T` might be `@IntVal(2) Integer`.
    // :: error: [return]
    return t = one;
  }
}
