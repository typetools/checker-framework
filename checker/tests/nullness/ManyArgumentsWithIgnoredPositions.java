// Each of three or more arguments has an ignored position that corresponds to the ignored positions
// of the other arguments.  Inference relates the variables at those positions to one another, and
// must reach a fixed point.

import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class ManyArgumentsWithIgnoredPositions {
  static class Box<T extends @Nullable Object> {}

  static <B extends @Nullable Object> List<B> mkList(Box<@NonNull B> b, B other) {
    throw new RuntimeException();
  }

  static <B extends @Nullable Object> List<List<B>> mkNested(Box<@NonNull B> b, B other) {
    throw new RuntimeException();
  }

  static <P extends @Nullable Object> P pick(P p1, P p2, P p3) {
    return p1;
  }

  static <U extends @Nullable Object> void noTarget(Box<@NonNull U> box, @NonNull U nn) {
    Arrays.asList(mkList(box, nn), mkList(box, nn));
    Arrays.asList(mkList(box, nn), mkList(box, nn), mkList(box, nn));
    Arrays.asList(
        mkList(box, nn), mkList(box, nn), mkList(box, nn), mkList(box, nn), mkList(box, nn));
    Stream.of(mkList(box, nn), mkList(box, nn), mkList(box, nn));
    pick(mkList(box, nn), mkList(box, nn), mkList(box, nn));
    pick(mkNested(box, nn), mkNested(box, nn), mkNested(box, nn));
  }

  static <U extends @Nullable Object> void target(
      Box<@NonNull U> box, @NonNull U nn, @Nullable U nble) {
    List<@NonNull U> l1 = pick(mkList(box, nn), mkList(box, nn), mkList(box, nn));
    List<@Nullable U> l2 = pick(mkList(box, nn), mkList(box, nble), mkList(box, nn));
    // :: error: (type.arguments.not.inferred)
    List<@NonNull U> l3 = pick(mkList(box, nn), mkList(box, nn), mkList(box, nble));
    // :: error: (type.arguments.not.inferred)
    List<@NonNull U> l4 = pick(mkList(box, nble), mkList(box, nn), mkList(box, nn));
  }
}
