```gradle
plugins {
    id 'java'
}

// コメント
def version = "1.0.${System.getenv('BUILD') ?: '0'}"

dependencies {
    implementation "org.example:lib:$version"
    testImplementation 'junit:junit:4.13'
}

task hello {
    doLast { println 'Hello' }
}
```

```groovy
#!/usr/bin/env groovy
class Greeter {
    String name
    def greet() { "Hello, ${name}!" }
}
assert new Greeter(name: 'あ').greet() == /Hello, あ!/
```
