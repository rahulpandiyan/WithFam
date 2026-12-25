package app.withfam.server

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication
class WithFamApplication

fun main(args: Array<String>) {
    runApplication<WithFamApplication>(*args)
}
