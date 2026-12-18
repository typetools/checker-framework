// @below-java17-jdk-skip-test

// Test that a `yield` statement within a finally block does not prevent ownership transfer at a
// `return` statement in the try block.

import java.io.*;
import org.checkerframework.checker.mustcall.qual.*;

abstract class FinallyYield {

  public abstract int choice();

  // OK: the yield statement exits only a switch expression within the finally block, so the
  // finally block completes normally.
  public @Owning Closeable yieldWithinFinally(@Owning Closeable r1) {
    try {
      return r1;
    } finally {
      int unused =
          switch (choice()) {
            case 0 -> 0;
            default -> {
              yield 1;
            }
          };
    }
  }
}
