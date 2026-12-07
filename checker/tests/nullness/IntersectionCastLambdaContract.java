// A lambda that is cast to an intersection type implements the functional method of every bound,
// so it must satisfy the contract of each of them, not just of the one that javac chooses.

import java.io.Serializable;
import org.checkerframework.checker.nullness.qual.Nullable;

public class IntersectionCastLambdaContract {

  interface Wide {
    Object get();
  }

  interface Narrow<T extends @Nullable Object> {
    T get();
  }

  interface WideSink {
    void accept(@Nullable String s);
  }

  interface NarrowSink<T extends @Nullable Object> {
    void accept(T s);
  }

  void returns() {
    // :: error: [return]
    Object o1 = (Wide & Narrow<@Nullable String>) () -> null;
    // :: error: [return]
    Object o2 = (Narrow<@Nullable String> & Wide) () -> null;
    Object o3 =
        (Wide & Narrow<@Nullable String>)
            () -> {
              // :: error: [return]
              return null;
            };
    Object o4 = (Wide & Narrow<@Nullable String>) () -> "ok";
    Object o5 = (Serializable & Wide & Narrow<String>) () -> "ok";
    // :: error: [return]
    Object o6 = (Wide & Narrow<String>) () -> null;
  }

  void parameters() {
    // :: error: [lambda.param]
    Object o1 = (WideSink & NarrowSink<String>) (String s) -> {};
    Object o2 = (WideSink & NarrowSink<String>) (@Nullable String s) -> {};
  }
}
