// A test of iteration over a resource whose iterator() method returns @MustCallAlias.  The
// iterator() call might throw an exception before the iterator variable is assigned, so the store
// at a handler that the call's exceptions reach has no @MustCall type for the iterator variable.
// The iterator variable is a resource alias of the resource.

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.io.Reader;
import java.util.Iterator;
import org.checkerframework.checker.mustcall.qual.MustCallAlias;

class MustCallAliasIterator {

  static class LineReader extends BufferedReader implements Iterable<String>, Iterator<String> {
    @MustCallAlias LineReader(@MustCallAlias Reader in) {
      super(in);
    }

    LineReader(String filename) throws IOException {
      this(new FileReader(filename));
    }

    @Override
    @SuppressWarnings("mustcall:override.return") // the iterator is this, which must be closed
    public @MustCallAlias Iterator<String> iterator(@MustCallAlias LineReader this) {
      return this;
    }

    @Override
    public boolean hasNext() {
      return false;
    }

    @Override
    public String next() {
      throw new Error();
    }
  }

  static void process(String s) throws IOException {}

  void tryWithResources(String filename) throws IOException {
    try (LineReader lr = new LineReader(filename)) {
      for (String line : lr) {
        process(line);
      }
    }
  }

  void closeInFinally(String filename) throws IOException {
    LineReader lr = new LineReader(filename);
    try {
      for (String line : lr) {
        process(line);
      }
    } finally {
      lr.close();
    }
  }

  void leakInCatch(String filename) throws IOException {
    // :: error: (required.method.not.called)
    LineReader lr = new LineReader(filename);
    try {
      for (String line : lr) {
        process(line);
      }
    } catch (IOException e) {
      return;
    }
    lr.close();
  }

  // The loop body is empty, so only the implicit calls of the enhanced for loop could reach the
  // handler.  Those calls declare no checked exceptions, and by default the Resource Leak Checker
  // ignores the unchecked exceptions that they might throw.  So no path reaches the handler, and
  // `lr` is closed on every path.
  void noLeakViaImplicitIteratorCalls(String filename) throws IOException {
    LineReader lr = new LineReader(filename);
    try {
      for (String line : lr) {}
    } catch (Exception e) {
      return;
    }
    lr.close();
  }

  // Test case for https://github.com/typetools/checker-framework/issues/8578 .
  void leakExplicitIterator(String filename) throws IOException {
    // :: error: (required.method.not.called)
    LineReader lr = new LineReader(filename);
    try {
      Iterator<String> it = lr.iterator();
      while (it.hasNext()) {
        process(it.next());
      }
    } catch (Exception e) {
      return;
    }
    lr.close();
  }

  void leakNoIterator(String filename) throws IOException {
    // :: error: (required.method.not.called)
    LineReader lr = new LineReader(filename);
    try {
      process(lr.readLine());
    } catch (Exception e) {
      return;
    }
    lr.close();
  }
}
