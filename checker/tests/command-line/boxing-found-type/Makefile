.PHONY: all test clean

all:
	-${JAVAC} -processor org.checkerframework.checker.interning.InterningChecker BoxingFoundType.java 2>&1 | grep -v '^Picked up JAVA_TOOL_OPTIONS: ' > BoxingFoundType.actual 2>&1
	diff -u BoxingFoundType.goal BoxingFoundType.actual
	-${JAVAC} -processor org.checkerframework.checker.interning.InterningChecker BoxingNarrowingFoundType.java 2>&1 | grep -v '^Picked up JAVA_TOOL_OPTIONS: ' > BoxingNarrowingFoundType.actual 2>&1
	diff -u BoxingNarrowingFoundType.goal BoxingNarrowingFoundType.actual
	-${JAVAC} -processor org.checkerframework.checker.signedness.SignednessChecker WideningFoundType.java 2>&1 | grep -v '^Picked up JAVA_TOOL_OPTIONS: ' > WideningFoundType.actual 2>&1
	diff -u WideningFoundType.goal WideningFoundType.actual

test: all

clean:
	rm -f BoxingFoundType.actual BoxingNarrowingFoundType.actual WideningFoundType.actual
