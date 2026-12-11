import java.util.Arrays;
import org.checkerframework.checker.interning.qual.Interned;

// An array initializer that boxes a primitive gets the qualifiers of the boxed value.
public class BoxingArrayInitializer {
  void box(int i, long l) {
    Object o = Arrays.stream(new Integer[] {i, i - 1});
    Object p = Arrays.asList(new Long[] {l, l + 1});
    Integer[] a = new Integer[] {i, i};
    // :: error: [array.initializer]
    @Interned Integer[] b = new @Interned Integer[] {i};
  }

  void unbox(Integer x) {
    @Interned int[] a = new int[] {x, 1};
  }
}
