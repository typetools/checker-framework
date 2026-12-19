import java.util.Iterator;
import java.util.List;
import org.checkerframework.framework.testchecker.util.*;

// The loop variable gets the element type of the iterable expression, even when assignment
// conversion unboxes, boxes, or widens the element.
public class EnhancedForConversion {
  @Odd Integer[] field;

  @Odd Integer[] method() {
    throw new Error();
  }

  void unboxList(List<@Odd Integer> list) {
    for (int x : list) {
      @Odd int y = x;
    }
  }

  void unboxAndWidenList(List<@Odd Integer> list) {
    for (long x : list) {
      @Odd long y = x;
    }
  }

  void unboxWildcardList(List<? extends @Odd Integer> list) {
    for (int x : list) {
      @Odd int y = x;
    }
  }

  void unboxAndWidenWildcardList(List<? extends @Odd Integer> list) {
    for (long x : list) {
      @Odd long y = x;
    }
  }

  <T extends @Odd Integer> void unboxTypeVariableList(List<T> list) {
    for (int x : list) {
      @Odd int y = x;
    }
  }

  <T extends @Odd Integer> void unboxTypeVariableWildcardList(List<? extends T> list) {
    for (int x : list) {
      @Odd int y = x;
    }
  }

  <T extends @Odd Integer> void unboxAndWidenTypeVariableWildcardList(List<? extends T> list) {
    for (long x : list) {
      @Odd long y = x;
    }
  }

  // The capture of IntegerBounded<? extends @Odd Number> has upper bound @Odd Integer, the greatest
  // lower bound of the wildcard's bound and the type parameter's bound.  So, the loop unboxes the
  // result of next(), even though the wildcard's bound, Number, is not a boxed primitive.
  abstract static class IntegerBounded<E extends Integer> implements Iterable<E> {}

  void unboxCaptureBound(IntegerBounded<? extends @Odd Number> xs) {
    for (int x : xs) {
      @Odd int y = x;
    }
  }

  void unboxAndWidenCaptureBound(IntegerBounded<? extends @Odd Number> xs) {
    for (long x : xs) {
      @Odd long y = x;
    }
  }

  // The return type of iterator() is Iterator<@Odd Integer>, so next() returns an @Odd Integer.
  abstract static class OddIntegers implements Iterable<@Odd Integer> {
    @Override
    public abstract Iterator<@Odd Integer> iterator();
  }

  void unboxIterable(OddIntegers odds) {
    for (int x : odds) {
      @Odd int y = x;
    }
  }

  void unboxAndWidenIterable(OddIntegers odds) {
    for (long x : odds) {
      @Odd long y = x;
    }
  }

  // RawSource.iterator() returns a raw type.  Neither iterator() method overrides the other.
  // Iterator<String> is a subtype of the raw Iterator, so the loop calls Iterable.iterator().  (The
  // Nullness Checker test EnhancedForIteratorResolution.java tests a call that resolves to a method
  // whose return type is return-type-substitutable only by unchecked conversion.)
  @SuppressWarnings("rawtypes")
  interface RawSource {
    Iterator iterator();
  }

  @SuppressWarnings("unchecked")
  interface RawIterable extends RawSource, Iterable<String> {}

  void rawIterator(RawIterable strings) {
    for (String s : strings) {}
  }

  // Iterator<String> is a subtype of the raw Iterator, so the above test does not require unchecked
  // conversion.  Neither RawSubIterator nor Iterator<String> is a subtype of the other, so method
  // resolution chooses RawSubSource.iterator() only because RawSubIterator is
  // return-type-substitutable for Iterator<String> by unchecked conversion.
  @SuppressWarnings("rawtypes")
  interface RawSubIterator extends Iterator {}

  interface RawSubSource {
    RawSubIterator iterator();
  }

  @SuppressWarnings("unchecked")
  interface RawSubIterable extends RawSubSource, Iterable<String> {}

  void rawSubIterator(RawSubIterable strings) {
    for (String s : strings) {}
  }

  // RawOddIntegers.iterator() returns a raw type, but JLS 14.14.2 says that the loop's iterator
  // has type Iterator<@Odd Integer>, so the loop unboxes the result of next().
  @SuppressWarnings({"rawtypes", "unchecked"})
  abstract static class RawOddIntegers implements Iterable<@Odd Integer> {
    @Override
    public abstract Iterator iterator();
  }

  void unboxRawIterator(RawOddIntegers odds) {
    for (int x : odds) {
      @Odd int y = x;
    }
  }

  void unboxAndWidenRawIterator(RawOddIntegers odds) {
    for (long x : odds) {
      @Odd long y = x;
    }
  }

  void unboxArray(@Odd Integer[] array) {
    for (int x : array) {
      @Odd int y = x;
    }
  }

  void unboxAndWidenArray(@Odd Integer[] array) {
    for (long x : array) {
      @Odd long y = x;
    }
  }

  void widenArray(@Odd int[] array) {
    for (long x : array) {
      @Odd long y = x;
    }
  }

  void boxArray(@Odd int[] array) {
    for (Integer x : array) {
      @Odd Integer y = x;
    }
  }

  void boxArrayToSupertype(@Odd int[] array) {
    for (Number x : array) {
      @Odd Number y = x;
    }
    for (Object x : array) {
      @Odd Object y = x;
    }
  }

  void unboxArrayField() {
    for (int x : field) {
      @Odd int y = x;
    }
    for (int x : this.field) {
      @Odd int y = x;
    }
  }

  void unboxArrayMethod() {
    for (int x : method()) {
      @Odd int y = x;
    }
  }
}
