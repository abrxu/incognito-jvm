.PHONY: test jar evaluate

test:
	./mvnw test

jar:
	./mvnw package

evaluate:
	./mvnw -pl core test
	java -cp core/target/classes:core/target/test-classes incognito.Evaluate "$(DATA)"
