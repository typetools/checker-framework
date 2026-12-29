import org.checkerframework.checker.index.qual.IndexFor;
import org.checkerframework.checker.index.qual.LTLengthOf;
import org.checkerframework.checker.index.qual.NonNegative;
import org.checkerframework.checker.index.qual.SameLen;
import org.checkerframework.common.value.qual.MinLen;

// Assigning an array element does not affect a fact about an element whose index is a different
// integral literal.
public class ArrayElementLiteralIndex {

  void differentLiteral(int @MinLen(2) [][] rows, @NonNegative int i, int[] c) {
    if (i < rows[1].length) {
      rows[0] = c;
      rows[1][i] = 0;
    }
  }

  void sameLiteral(int @MinLen(2) [][] rows, @NonNegative int i, int[] c) {
    if (i < rows[1].length) {
      rows[1] = c;
      // :: error: [array.access.unsafe.high.range]
      rows[1][i] = 0;
    }
  }

  // `k` might be 1.
  void variableTargetIndex(
      int @MinLen(2) [][] rows, @NonNegative int i, @IndexFor("#1") int k, int[] c) {
    if (i < rows[1].length) {
      rows[k] = c;
      // :: error: [array.access.unsafe.high.range]
      rows[1][i] = 0;
    }
  }

  // `k` might be 0.
  void variableFactIndex(
      int @MinLen(2) [][] rows, @NonNegative int i, @IndexFor("#1") int k, int[] c) {
    if (i < rows[k].length) {
      rows[0] = c;
      // :: error: [array.access.unsafe.high.range]
      rows[k][i] = 0;
    }
  }

  // `other` might be an alias of `rows`, but `other[0]` is not `rows[1]`.
  void aliasDifferentLiteral(
      int @MinLen(2) [][] rows, int @MinLen(2) [][] other, @NonNegative int i, int[] c) {
    if (i < rows[1].length) {
      other[0] = c;
      rows[1][i] = 0;
    }
  }

  // `other` might be an alias of `rows`.
  void aliasSameLiteral(
      int @MinLen(2) [][] rows, int @MinLen(2) [][] other, @NonNegative int i, int[] c) {
    if (i < rows[1].length) {
      other[1] = c;
      // :: error: [array.access.unsafe.high.range]
      rows[1][i] = 0;
    }
  }

  // The fact names two array elements.  `cube[1]` is not an `int[]`, so it is not assigned.  The
  // index of `cube[1][0]` differs from that of the target.
  void nestedDifferentLiteral(int @MinLen(2) [] @MinLen(2) [][] cube, @NonNegative int i, int[] c) {
    if (i < cube[1][0].length) {
      cube[0][1] = c;
      @LTLengthOf("cube[1][0]") int k = i;
    }
  }

  // `cube[0]` and `cube[1]` might be the same array.
  void nestedSameLiteral(int @MinLen(2) [] @MinLen(2) [][] cube, @NonNegative int i, int[] c) {
    if (i < cube[1][0].length) {
      cube[0][0] = c;
      // :: error: [assignment]
      @LTLengthOf("cube[1][0]") int k = i;
    }
  }

  void nestedOuterDifferentLiteral(
      int @MinLen(2) [] @MinLen(2) [][] cube, @NonNegative int i, int @MinLen(2) [][] c) {
    if (i < cube[1][0].length) {
      cube[0] = c;
      @LTLengthOf("cube[1][0]") int k = i;
    }
  }

  // The assignment changes `cube[1]`, even though the last index in `cube[1][0]` is not 1.
  void nestedOuterSameLiteral(
      int @MinLen(2) [] @MinLen(2) [][] cube, @NonNegative int i, int @MinLen(2) [][] c) {
    if (i < cube[1][0].length) {
      cube[1] = c;
      // :: error: [assignment]
      @LTLengthOf("cube[1][0]") int k = i;
    }
  }

  // `objects` might be an alias of `cube` or of `cube[1]`, because arrays are covariant.
  void objectArrayDifferentLiteral(
      int @MinLen(3) [] @MinLen(3) [][] cube,
      Object @MinLen(3) [] objects,
      @NonNegative int i,
      Object c) {
    if (i < cube[1][0].length) {
      objects[2] = c;
      @LTLengthOf("cube[1][0]") int k = i;
    }
  }

  // `objects` might be an alias of `cube[1]`.
  void objectArraySameInnerLiteral(
      int @MinLen(3) [] @MinLen(3) [][] cube,
      Object @MinLen(3) [] objects,
      @NonNegative int i,
      Object c) {
    if (i < cube[1][0].length) {
      objects[0] = c;
      // :: error: [assignment]
      @LTLengthOf("cube[1][0]") int k = i;
    }
  }

  // `objects` might be an alias of `cube`.
  void objectArraySameOuterLiteral(
      int @MinLen(3) [] @MinLen(3) [][] cube,
      Object @MinLen(3) [] objects,
      @NonNegative int i,
      Object c) {
    if (i < cube[1][0].length) {
      objects[1] = c;
      // :: error: [assignment]
      @LTLengthOf("cube[1][0]") int k = i;
    }
  }

  void accessWithinIndexDifferentLiteral(
      int @MinLen(2) [][] rows,
      @IndexFor("#1") int @MinLen(2) [] indices,
      @NonNegative int i,
      @IndexFor("#1") int newIndex) {
    if (i < rows[indices[0]].length) {
      indices[1] = newIndex;
      @LTLengthOf("rows[indices[0]]") int k = i;
    }
  }

  void accessWithinIndexSameLiteral(
      int @MinLen(2) [][] rows,
      @IndexFor("#1") int @MinLen(2) [] indices,
      @NonNegative int i,
      @IndexFor("#1") int newIndex) {
    if (i < rows[indices[0]].length) {
      indices[0] = newIndex;
      // :: error: [assignment]
      @LTLengthOf("rows[indices[0]]") int k = i;
    }
  }

  // `rows[0].length` might be 1.
  void accessWithinIndexOfSameArray(int @MinLen(2) [][] rows, @NonNegative int i, int[] c) {
    if (rows[0].length < rows.length && i < rows[rows[0].length].length) {
      rows[1] = c;
      // :: error: [assignment]
      @LTLengthOf("rows[rows[0].length]") int k = i;
    }
  }

  // The value of 'a' is 97.
  void charLiteralSameValue(int @MinLen(99) [][] rows, @NonNegative int i, int[] c) {
    if (i < rows[97].length) {
      rows['a'] = c;
      // :: error: [assignment]
      @LTLengthOf("rows[97]") int k = i;
    }
  }

  void charLiteralDifferentValue(int @MinLen(99) [][] rows, @NonNegative int i, int[] c) {
    if (i < rows[98].length) {
      rows['a'] = c;
      @LTLengthOf("rows[98]") int k = i;
    }
  }

  void longLiteralSameValue(int @MinLen(2) [][] rows, @LTLengthOf("#1[1L]") int i, int[] c) {
    int j = i;
    rows[1] = c;
    // :: error: [assignment]
    @LTLengthOf("rows[1L]") int k = j;
  }

  void longLiteralDifferentValue(int @MinLen(2) [][] rows, @LTLengthOf("#1[1L]") int i, int[] c) {
    int j = i;
    rows[0] = c;
    @LTLengthOf("rows[1L]") int k = j;
  }

  void hexadecimalLiteralSameValue(int @MinLen(17) [][] rows, @NonNegative int i, int[] c) {
    if (i < rows[16].length) {
      rows[0x10] = c;
      // :: error: [assignment]
      @LTLengthOf("rows[16]") int k = i;
    }
  }

  void hexadecimalLiteralDifferentValue(int @MinLen(17) [][] rows, @NonNegative int i, int[] c) {
    if (i < rows[10].length) {
      rows[0x10] = c;
      @LTLengthOf("rows[10]") int k = i;
    }
  }

  // The value of `(byte) 256` is 0.
  void castTargetIndex(int @MinLen(257) [][] rows, @NonNegative int i, int[] c) {
    if (i < rows[0].length) {
      rows[(byte) 256] = c;
      // :: error: [assignment]
      @LTLengthOf("rows[0]") int k = i;
    }
  }

  void offsetDifferentLiteral(int[] a, int @MinLen(2) [] sizes, @NonNegative int i) {
    if (i + sizes[0] < a.length) {
      sizes[1]++;
      sizes[1] += 2;
      @LTLengthOf(value = "a", offset = "sizes[0]") int k = i;
    }
  }

  void offsetSameLiteral(int[] a, int @MinLen(2) [] sizes, @NonNegative int i) {
    if (i + sizes[0] < a.length) {
      sizes[0]--;
      // :: error: [assignment]
      @LTLengthOf(value = "a", offset = "sizes[0]") int k = i;
    }
  }

  void sameLenDifferentLiteral(int @MinLen(2) [][] rows, int[] saved, int[] c) {
    if (rows[1].length == saved.length) {
      rows[0] = c;
      int @SameLen("rows[1]") [] k = saved;
    }
  }

  void sameLenSameLiteral(int @MinLen(2) [][] rows, int[] saved, int[] c) {
    if (rows[1].length == saved.length) {
      rows[1] = c;
      // :: error: [assignment]
      int @SameLen("rows[1]") [] k = saved;
    }
  }

  static class Base {
    int[] arr = new int[0];
  }

  static final class Left extends Base {}

  static final class Right extends Base {}

  // `h` cannot be an element of `boxes`, so the assignment does not change `h.arr`.  The second
  // test
  // establishes the bound of `h.arr.length` again, because assigning `arr` discards it.
  void selectorReadsFieldOfNonAliasingReceiver(Left[] boxes, Right h, int[] b) {
    if (h.arr.length < boxes.length) {
      boxes[h.arr.length].arr = b;
      if (h.arr.length < boxes.length) {
        int @SameLen("b") [] c = boxes[h.arr.length].arr;
      }
    }
  }

  // `h` might be an element of `boxes`, so the assignment might change `h.arr`.
  void selectorReadsFieldOfAliasingReceiver(Left[] boxes, Base h, int[] b) {
    if (h.arr.length < boxes.length) {
      boxes[h.arr.length].arr = b;
      if (h.arr.length < boxes.length) {
        // :: error: [assignment]
        int @SameLen("b") [] c = boxes[h.arr.length].arr;
      }
    }
  }

  // The dimension does not read the assigned element.
  void dimensionReadsDifferentLiteral(int @MinLen(2) [][] rows) {
    rows[0] = new int[rows[1].length + 1];
    @LTLengthOf("rows[0]") int k = rows[1].length;
  }

  // After the assignment, `rows[0].length` is the length of the new array.
  void dimensionReadsSameLiteral(int @MinLen(2) [][] rows) {
    rows[0] = new int[rows[0].length + 1];
    // :: error: [assignment]
    @LTLengthOf("rows[0]") int k = rows[0].length;
  }

  void lambdaCapturesDifferentLiteral(int @MinLen(2) [][] rows, @NonNegative int i) {
    if (i < rows[0].length) {
      Runnable r =
          () -> {
            rows[0][i] = 0;
          };
      rows[1] = new int[0];
    }
  }
}
