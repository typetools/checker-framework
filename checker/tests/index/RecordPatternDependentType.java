// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// A dependent-type qualifier on a record component is viewpoint-adapted to the value that a record
// pattern matches.  In the qualifier, `this` is the record, not the class that contains the
// pattern.

import org.checkerframework.checker.index.qual.IndexFor;
import org.checkerframework.checker.index.qual.LTLengthOf;
import org.checkerframework.checker.index.qual.NonNegative;

public class RecordPatternDependentType {

  record ArrayAndIndex(int[] arr, @IndexFor("this.arr") int i) {}

  // This field is unrelated to the record component of the same name.
  final int[] arr = new int[0];

  int accessor(ArrayAndIndex r) {
    int i = r.i();
    // :: error: [array.access.unsafe.high]
    return this.arr[i];
  }

  int varPattern(ArrayAndIndex r) {
    if (r instanceof ArrayAndIndex(var a, var i)) {
      // :: error: [array.access.unsafe.high]
      return this.arr[i];
    }
    return 0;
  }

  int explicitPattern(ArrayAndIndex r) {
    if (r instanceof ArrayAndIndex(int[] a, int i)) {
      // :: error: [array.access.unsafe.high]
      return this.arr[i];
    }
    return 0;
  }

  int caseLabel(ArrayAndIndex r) {
    return switch (r) {
      // :: error: [array.access.unsafe.high]
      case ArrayAndIndex(var a, var i) -> this.arr[i];
    };
  }

  int arrayOfRecord(ArrayAndIndex r) {
    if (r instanceof ArrayAndIndex(var a, var i)) {
      return r.arr[i];
    }
    return 0;
  }

  static final int[] STATIC = new int[10];

  // `i` may equal STATIC.length.
  record TwoArrays(
      int[] arr,
      @LTLengthOf(
              value = {"this.arr", "RecordPatternDependentType.STATIC"},
              offset = {"0", "-1"})
          @NonNegative int i) {}

  TwoArrays getTwoArrays() {
    throw new Error();
  }

  int unstableReceiver() {
    // getTwoArrays() is not deterministic, so "this.arr" cannot be adapted.  Dropping it alone
    // would pair STATIC with offset "0" rather than "-1".
    if (getTwoArrays() instanceof TwoArrays(var a, var i)) {
      // :: error: [array.access.unsafe.high]
      return STATIC[i];
    }
    return 0;
  }

  int unstableReceiverThisField() {
    // getTwoArrays() is not deterministic, so the type of `i` must not mention "this.arr", which
    // here would refer to the field of RecordPatternDependentType.
    if (getTwoArrays() instanceof TwoArrays(var a, var i)) {
      // :: error: [array.access.unsafe.high]
      return this.arr[i];
    }
    return 0;
  }
}
