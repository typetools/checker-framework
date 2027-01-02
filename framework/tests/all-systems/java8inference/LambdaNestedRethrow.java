// Test case for a lambda in which nested `try` statements each rethrow the same exception multiple
// times.  If type argument inference did not discard duplicate exceptions, it would process 10^7 of
// them, which takes excessive time and memory.

import java.io.IOException;

public class LambdaNestedRethrow {

  interface ThrowingSupplier<T, E extends Exception> {
    T get() throws E;
  }

  static <T, E extends IOException> T call(ThrowingSupplier<T, E> supplier) throws E {
    return supplier.get();
  }

  static String mightThrow() throws IOException {
    return "";
  }

  static void nestedRethrow(int i) throws IOException {
    call(() -> {
      try {
        try {
          try {
            try {
              try {
                try {
                  try {
                    return mightThrow();
                  } catch (Exception e1) {
                    switch (i) {
                      case 1 -> throw e1;
                      case 2 -> throw e1;
                      case 3 -> throw e1;
                      case 4 -> throw e1;
                      case 5 -> throw e1;
                      case 6 -> throw e1;
                      case 7 -> throw e1;
                      case 8 -> throw e1;
                      case 9 -> throw e1;
                      default -> throw e1;
                    }
                  }
                } catch (Exception e2) {
                  switch (i) {
                    case 1 -> throw e2;
                    case 2 -> throw e2;
                    case 3 -> throw e2;
                    case 4 -> throw e2;
                    case 5 -> throw e2;
                    case 6 -> throw e2;
                    case 7 -> throw e2;
                    case 8 -> throw e2;
                    case 9 -> throw e2;
                    default -> throw e2;
                  }
                }
              } catch (Exception e3) {
                switch (i) {
                  case 1 -> throw e3;
                  case 2 -> throw e3;
                  case 3 -> throw e3;
                  case 4 -> throw e3;
                  case 5 -> throw e3;
                  case 6 -> throw e3;
                  case 7 -> throw e3;
                  case 8 -> throw e3;
                  case 9 -> throw e3;
                  default -> throw e3;
                }
              }
            } catch (Exception e4) {
              switch (i) {
                case 1 -> throw e4;
                case 2 -> throw e4;
                case 3 -> throw e4;
                case 4 -> throw e4;
                case 5 -> throw e4;
                case 6 -> throw e4;
                case 7 -> throw e4;
                case 8 -> throw e4;
                case 9 -> throw e4;
                default -> throw e4;
              }
            }
          } catch (Exception e5) {
            switch (i) {
              case 1 -> throw e5;
              case 2 -> throw e5;
              case 3 -> throw e5;
              case 4 -> throw e5;
              case 5 -> throw e5;
              case 6 -> throw e5;
              case 7 -> throw e5;
              case 8 -> throw e5;
              case 9 -> throw e5;
              default -> throw e5;
            }
          }
        } catch (Exception e6) {
          switch (i) {
            case 1 -> throw e6;
            case 2 -> throw e6;
            case 3 -> throw e6;
            case 4 -> throw e6;
            case 5 -> throw e6;
            case 6 -> throw e6;
            case 7 -> throw e6;
            case 8 -> throw e6;
            case 9 -> throw e6;
            default -> throw e6;
          }
        }
      } catch (Exception e7) {
        switch (i) {
          case 1 -> throw e7;
          case 2 -> throw e7;
          case 3 -> throw e7;
          case 4 -> throw e7;
          case 5 -> throw e7;
          case 6 -> throw e7;
          case 7 -> throw e7;
          case 8 -> throw e7;
          case 9 -> throw e7;
          default -> throw e7;
        }
      }
    });
  }
}
