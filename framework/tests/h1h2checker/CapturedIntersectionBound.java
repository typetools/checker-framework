// The capture of a wildcard whose bound is a type variable can have an upper bound that is an
// intersection type, such as `T & Runnable`. The qualifiers of that upper bound come from the upper
// bound of `T`, not from its lower bound.

import java.io.Serializable;
import org.checkerframework.framework.testchecker.h1h2checker.quals.*;

public class CapturedIntersectionBound {

  interface RunnableBox<E extends Runnable> {
    E get();
  }

  interface H1S1RunnableBox<E extends @H1S1 Runnable> {
    E get();
  }

  <T extends Serializable> void unqualifiedBounds(RunnableBox<? extends T> box) {
    Runnable r = box.get();
    // :: error: (assignment)
    @H1S1 Runnable r1 = box.get();
    // :: error: (assignment)
    @H1S1 Serializable s1 = box.get();
    T t = box.get();
  }

  <T extends @H1S1 Serializable> void qualifiedTypeVariable(RunnableBox<? extends T> box) {
    @H1S1 Runnable r1 = box.get();
    // :: error: (assignment)
    @H1S2 Runnable r2 = box.get();
    @H1S1 Serializable s1 = box.get();
    T t = box.get();
  }

  <T extends Serializable> void qualifiedTypeParameter(H1S1RunnableBox<? extends T> box) {
    @H1S1 Runnable r1 = box.get();
    // :: error: (assignment)
    @H1S2 Runnable r2 = box.get();
    T t = box.get();
  }
}
