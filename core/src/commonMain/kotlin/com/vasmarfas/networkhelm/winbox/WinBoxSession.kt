package com.vasmarfas.networkhelm.winbox

// not a data class: its toString would print the password into a log. A session of RoMON has the RoMON id of the router as its
// address and the address of the agent in agent
class WinBoxSession(val address: String, val user: String, val password: String, val group: String, val comment: String, val ip: String, val agent: String = "")

class WinBoxBookException(message: String) : Exception(message)
