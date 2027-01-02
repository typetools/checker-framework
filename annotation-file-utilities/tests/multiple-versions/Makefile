# Tests running the annotator once on multiple Java files that declare the same class.
#
# A JAIF annotates the first bound of each type parameter.  The text that the annotator inserts
# depends on the existing bound, which differs between the two versions of each nested class.  The
# text that is inserted in one file must not affect the text that is inserted in the next file.

# Put user-specific changes in your own Makefile.user.
# Make will silently continue if that file does not exist.
-include ../Makefile.user

JAVA?=java

AFU_JAR := ../../dist/annotation-file-utilities-all.jar

# Need --add-opens to access CommandLine.parse dynamically to check its type.
JAVA_OPENS := \
	--add-opens jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED \
	--add-opens jdk.compiler/com.sun.tools.javac.code=ALL-UNNAMED \
	--add-opens jdk.compiler/com.sun.tools.javac.main=ALL-UNNAMED \
	--add-opens jdk.compiler/com.sun.tools.javac.tree=ALL-UNNAMED \
	--add-opens jdk.compiler/com.sun.tools.javac.util=ALL-UNNAMED \
	--add-opens jdk.internal.opt/jdk.internal.opt=ALL-UNNAMED

.PHONY: all test clean default
default: all

test: all

# Each result is renamed from `.java` to `.output` so that the code formatter ignores the result.
#
# The `--in-place` command-line argument is necessary because `-d` would write both versions to the
# same file.
all: clean
	mkdir output
	cp -R version1 version2 output
	$(JAVA) $(JAVA_OPENS) -cp $(AFU_JAR) \
	org.checkerframework.afu.annotator.Main \
	--abbreviate=false \
	--in-place \
	Versions.jaif \
	output/version1/Versions.java \
	output/version2/Versions.java
	mv output/version1/Versions.java version1.output
	mv output/version2/Versions.java version2.output
	rm -rf output
	diff -u version1.goal version1.output
	diff -u version2.goal version2.output

clean:
	@rm -rf output
	@rm -f *.output
