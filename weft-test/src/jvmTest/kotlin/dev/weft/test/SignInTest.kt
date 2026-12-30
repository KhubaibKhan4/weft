// Made by Weft from the screen "sign-in". It is yours to change.
// The first run needs WEFT_RECORD=1, which saves the pictures. Look at them before you commit them.

import dev.weft.core.*
import dev.weft.test.*
import kotlin.test.*

class SignInTest {
    private fun network() = FakeNetwork().apply {
        on("GET /offers/{any}", "{}") // what your server answers
        on("POST /sign-in", "{}") // what your server answers
    }

    @Test fun looksTheSame() { weftTest(screen, network(), policy = Policy(allowedHosts = setOf("api.example.com"))) { assertImage("signIn") } }
    @Test fun looksTheSameInTheDark() { weftTest(screen, network(), dark = true, policy = Policy(allowedHosts = setOf("api.example.com"))) { assertImage("signIn-dark") } }
    @Test fun looksTheSameOnATablet() { weftTest(screen, network(), size = androidx.compose.ui.unit.DpSize(androidx.compose.ui.unit.Dp(840f), androidx.compose.ui.unit.Dp(1100f)), policy = Policy(allowedHosts = setOf("api.example.com"))) { assertImage("signIn-tablet") } }
    @Test fun everythingCanBeTapped() { weftTest(screen, network(), policy = Policy(allowedHosts = setOf("api.example.com"))) { tapEverything() } }
    @Test fun field1KeepsWhatIsTyped() { weftTest(screen, network(), policy = Policy(allowedHosts = setOf("api.example.com"))) { fill("Email", "ann@example.com"); assertEquals("ann@example.com", this["mail"]) } }

    private val screen = Document.decode("""
        {
          "id": "sign-in",
          "root": {
            "type": "column",
            "props": {
              "spacing": 12
            },
            "modifier": {
              "padding": 16
            },
            "children": [
              {
                "type": "text",
                "props": {
                  "text": "Sign in",
                  "style": "headlineMedium"
                }
              },
              {
                "type": "textField",
                "props": {
                  "bind": "mail",
                  "label": "Email",
                  "kind": "email"
                }
              },
              {
                "type": "text",
                "props": {
                  "text": "Costs {{price}}"
                }
              },
              {
                "type": "button",
                "props": {
                  "text": "Send"
                },
                "on": {
                  "click": [
                    {
                      "do": "request",
                      "args": {
                        "url": "/sign-in",
                        "method": "POST"
                      },
                      "then": [
                        {
                          "do": "toast",
                          "args": {
                            "text": "Sent"
                          }
                        }
                      ]
                    }
                  ]
                }
              },
              {
                "type": "button",
                "props": {
                  "text": "Help"
                },
                "on": {
                  "click": [
                    {
                      "do": "confirm",
                      "args": {
                        "title": "Call us?",
                        "text": "We are here",
                        "do": [
                          {
                            "do": "set",
                            "args": {
                              "path": "open",
                              "value": true
                            }
                          }
                        ]
                      }
                    }
                  ]
                }
              },
              {
                "type": "button",
                "props": {
                  "text": "Terms"
                },
                "on": {
                  "click": [
                    {
                      "do": "navigate",
                      "args": {
                        "route": "terms",
                        "params": {}
                      }
                    }
                  ]
                }
              }
            ]
          },
          "state": {
            "mail": "",
            "price": "5${'$'}",
            "open": false
          },
          "sources": {
            "offers": {
              "url": "https://api.example.com/offers/{{size(mail)}}?a=1"
            }
          }
        }
    """)
}
