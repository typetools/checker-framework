// A resource type that inherits `void close()` and `void close() throws IOException` from two
// interfaces has a close() method that throws no checked exception, because javac merges the
// throws clauses.  So the implicit close() call of a try-with-resources statement cannot throw an
// IOException, and in quietThenNoisy() and noisyThenQuiet() the catch block is reachable only from
// the exceptional exit of foo(), where `s` is non-null.

import java.io.IOException;
import org.checkerframework.checker.nullness.qual.Nullable;

public class TryWithResourcesMergedClose {

  interface ClosesQuietly extends AutoCloseable {
    @Override
    void close();
  }

  interface ClosesNoisily extends AutoCloseable {
    @Override
    void close() throws IOException;
  }

  interface QuietThenNoisy extends ClosesQuietly, ClosesNoisily {}

  interface NoisyThenQuiet extends ClosesNoisily, ClosesQuietly {}

  interface AlsoClosesNoisily extends AutoCloseable {
    @Override
    void close() throws IOException;
  }

  // Both merged methods throw IOException, so the implicit close() call can throw IOException.
  interface BothNoisy extends ClosesNoisily, AlsoClosesNoisily {}

  interface ClosesWithException extends AutoCloseable {
    @Override
    void close() throws Exception;
  }

  // Both merged methods permit IOException, so the implicit close() call can throw IOException.
  interface NoisyAndException extends ClosesNoisily, ClosesWithException {}

  static void foo() throws IOException {}

  void quietThenNoisy(QuietThenNoisy r) {
    @Nullable String s = "hello";
    try (QuietThenNoisy res = r) {
      foo();
      s = null;
    } catch (IOException e) {
      s.length();
    }
  }

  void noisyThenQuiet(NoisyThenQuiet r) {
    @Nullable String s = "hello";
    try (NoisyThenQuiet res = r) {
      foo();
      s = null;
    } catch (IOException e) {
      s.length();
    }
  }

  void bothNoisy(BothNoisy r) {
    @Nullable String s = "hello";
    try (BothNoisy res = r) {
      foo();
      s = null;
    } catch (IOException e) {
      // :: error: (dereference.of.nullable)
      s.length();
    }
  }

  void noisyAndException(NoisyAndException r) {
    @Nullable String s = "hello";
    try (NoisyAndException res = r) {
      foo();
      s = null;
    } catch (IOException e) {
      // :: error: (dereference.of.nullable)
      s.length();
    }
  }
}
