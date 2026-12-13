/**
 *  **************** Chromecast Helper App  ****************
 *
 *  Design Usage:
 *  Simple way to help keep your Google/Nest devices alive.
 *  Chromecast Integration (beta) is required for use of this app.
 *
 *  Copyright 2019-2020 Bryan Turcotte (@bptworld)
 * 
 *  This App is free.  If you like and use this app, please be sure to mention it on the Hubitat forums!  Thanks.
 *
 *  Remember...I am not a programmer, everything I do takes a lot of time and research!
 *  Donations are never necessary but always appreciated.  Donations to support development efforts are accepted via: 
 *
 *  Paypal at: https://paypal.me/bptworld
 * 
 *  Unless noted in the code, ALL code contained within this app is mine. You are free to change, ripout, copy, modify or
 *  otherwise use the code in anyway you want. This is a hobby, I'm more than happy to share what I have learned and help
 *  the community grow. Have FUN with it!
 * 
 *-------------------------------------------------------------------------------------------------------------------
 *  Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except
 *  in compliance with the License. You may obtain a copy of the License at:
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software distributed under the License is distributed
 *  on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the License
 *  for the specific language governing permissions and limitations under the License.
 *
 * ------------------------------------------------------------------------------------------------------------------------------
 *
 *  If modifying this project, please keep the above header intact and add your comments/credits below - Thank you! -  @BPTWorld
 *
 *  App and Driver updates can be found at https://github.com/bptworld/Hubitat/
 *
 * ------------------------------------------------------------------------------------------------------------------------------
 *
 *  Changes:
 *
 *  2.0.3b - 12/13/26 - Local change (themarkwilliams, hubitat#25): each speaker is initialized in its own job, so one
 *                      speaker whose initialize() never returns (a wedged Cast port) holds only its own thread; a speaker
 *                      whose last call hasn't returned isn't called again until retryHours, so hung calls can't pile up
 *                      and stop the hub's scheduler; optional notification when a speaker gets stuck and when it recovers.
 *  2.0.3a - 11/20/26 - Local change (themarkwilliams): re-initialize on a fixed cron schedule instead of
 *                      a runIn chain, which stopped for good the first time speaker.initialize() threw; one speaker
 *                      failing no longer stops the others; re-initialize 60 s after every hub start.
 *  2.0.3 - 08/02/20 - Cosmetic changes
 *  2.0.2 - 06/13/20 - Minor changes
 *  2.0.1 - 04/27/20 - Cosmetic changes
 *  2.0.0 - 08/18/19 - Now App Watchdog 2 compliant
 *  1.0.0 - 07/21/19 - Initial release.
 *
 */

import groovy.time.TimeCategory
import java.text.SimpleDateFormat

def setVersion(){
    state.name = "Chromecast Helper"
	state.version = "2.0.3b"
}

definition(
    name: "Chromecast Helper",
    namespace: "BPTWorld",
    author: "Bryan Turcotte",
    description: "Simple way to help keep your Google/Nest devices alive.",
    category: "Convenience",
    iconUrl: "",
    iconX2Url: "",
    iconX3Url: "",
	importUrl: "https://raw.githubusercontent.com/bptworld/Hubitat/master/Apps/Chromecast%20Helper/CH.groovy",
)

preferences {
    page(name: "pageConfig")
}

def pageConfig() {
    dynamicPage(name: "", title: "", install: true, uninstall: true, refreshInterval:0) {
		display() 
        section("Instructions:", hideable: true, hidden: true) {
			paragraph "<b>Notes:</b>"
    		paragraph "Simple way to help keep your Google/Nest devices alive."
            paragraph "* Chromecast Integration (beta) is required for use of this app."
		}
		section(getFormat("header-green", "${getImage("Blank")}"+" Options")) {
			paragraph "This will send an 'initialize' every X minutes to help keep your Google/Nest speakers alive."
			input "speaker", "capability.speechSynthesis", title: "Choose your Google/Nest speaker(s)", required: true, multiple: true
            input "gInitRepeat", "number", title: "Initialize Google/Nest devices every X minutes? (recommended: 4)", required: true
            input "stuckMins", "number", title: "Call a speaker stuck when its initialize hasn't returned after X minutes (default 30)", required: false
            input "retryHours", "number", title: "Try a stuck speaker again every X hours (each try can leave one more hub thread waiting; default 3)", required: false
            input "notifyDevice", "capability.notification", title: "Notify when a speaker gets stuck or answers again (optional)", required: false, multiple: true
            paragraph "Pressing Done forgets which speakers are stuck, so they're tried again at once (do this after unplugging one)."
		}
        
        section(getFormat("header-green", "${getImage("Blank")}"+" App Control")) {
            input "pauseApp", "bool", title: "Pause App", defaultValue:false, submitOnChange:true            
            if(pauseApp) {
                if(app.label) {
                    if(!app.label.contains(" (Paused)")) {
                        app.updateLabel(app.label + " (Paused)")
                    }
                }
            } else {
                if(app.label) {
                    app.updateLabel(app.label - " (Paused)")
                }
            }
            paragraph "This app can be enabled/disabled by using a switch. The switch can also be used to enable/disable several apps at the same time."
            input "disableSwitch", "capability.switch", title: "Switch Device(s) to Enable / Disable this app", submitOnChange:true, required:false, multiple:true
        }
        
		section(getFormat("header-green", "${getImage("Blank")}"+" General")) {
            label title: "Enter a name for this automation", required:false
            input "logEnable", "bool", title: "Enable Debug Logging", description: "Enable logging for debugging.", defaultValue:false
		}
		display2()
	}
}

def installed() {
    log.debug "Installed with settings: ${settings}"
	initialize()
}

def updated() {	
    if(logEnable) log.debug "Updated with settings: ${settings}"
	unschedule()
    if(logEnable) runIn(3600, logsOff)
	initialize()
}

def initialize() {
    // 2.0.3a: a fixed cron schedule instead of a runIn chain (the chain died for good the first time
    // speaker.initialize() threw), plus a restart after every hub reboot.
    unschedule("initializeSpeaker")
    unsubscribe()
    subscribe(location, "systemStart", "hubStartHandler")
    clearBusy()
    checkEnableHandler()
    if(pauseApp || state.eSwitch) {
        log.info "${app.label} is Paused or Disabled"
    } else {
        setDefaults()
        Integer mins = Math.max(1, Math.min(59, (gInitRepeat ?: 4) as Integer))
        schedule("0 */${mins} * ? * *", "initializeSpeaker")
        runIn(5, "initializeSpeaker")
    }
}

def hubStartHandler(evt) {
    log.info "${app.label}: hub started, re-initializing speakers in 60 seconds"
    clearBusy()   // a reboot ends any hung calls
    runIn(60, "initializeSpeaker")
}

// 2.0.3b: atomicState keys per speaker: busy<id> = when its running initialize started (0 = none running),
// warned<id> = a "stuck" notification was sent. atomicState, not state: the per-speaker jobs run at the same time.
private String busyKey(id) { return "busy${id}".toString() }
private String warnKey(id) { return "warned${id}".toString() }

def clearBusy() {
    speaker?.each { s ->
        atomicState[busyKey(s.id)] = 0L
        atomicState[warnKey(s.id)] = false
    }
}

def initializeSpeaker() {
    checkEnableHandler()
    if(pauseApp || state.eSwitch) {
        log.info "${app.label} is Paused or Disabled"
    } else {
        if(logEnable) log.debug "In initializeSpeaker - Initializing ${speaker}"
        // 2.0.3b: each speaker in its own job, so a call that never returns holds only that job's thread,
        // and a speaker whose last call is still running isn't called again (until retryHours).
        Long stuckMs = ((stuckMins ?: 30) as Long) * 60000L
        Long retryMs = ((retryHours ?: 3) as Long) * 3600000L
        Long t = now()
        Integer n = 0
        speaker?.each { s ->
            String id = s.id as String
            Long started = (atomicState[busyKey(id)] ?: 0L) as Long
            if(started) {
                Long age = t - started
                if(age < stuckMs) {
                    if(logEnable) log.debug "${s.displayName}: last initialize still running (${(age / 1000) as Long} s), skipping"
                    return
                }
                if(!atomicState[warnKey(id)]) {
                    atomicState[warnKey(id)] = true
                    String msg = "${s.displayName} hasn't answered the hub for ${(age / 60000) as Long} min (its Cast service is probably stuck). Unplug it for 10 s; announcements that include it hang until then."
                    log.warn "${app.label}: ${msg}"
                    notifyDevice?.each { it.deviceNotification(msg) }
                }
                if(age < retryMs) return
                log.warn "${app.label}: trying ${s.displayName} again"
            }
            runInMillis(500L * n, "initOne", [data: [id: id], overwrite: false])
            n++
        }
    }
}

def initOne(data) {
    String id = data?.id as String
    def s = speaker?.find { (it.id as String) == id }
    if(!s) return
    atomicState[busyKey(id)] = now()
    try {
        s.initialize()
    } catch (e) {
        log.warn "${app.label}: initialize failed on ${s.displayName}: ${e.message}"
    }
    atomicState[busyKey(id)] = 0L
    if(atomicState[warnKey(id)]) {
        atomicState[warnKey(id)] = false
        String msg = "${s.displayName} answers the hub again."
        log.info "${app.label}: ${msg}"
        notifyDevice?.each { it.deviceNotification(msg) }
    }
}
    
// ********** Normal Stuff **********

def logsOff() {
    log.info "${app.label} - Debug logging auto disabled"
    app?.updateSetting("logEnable",[value:"false",type:"bool"])
}

def checkEnableHandler() {
    state.eSwitch = false
    if(disableSwitch) { 
        if(logEnable) log.debug "In checkEnableHandler - disableSwitch: ${disableSwitch}"
        disableSwitch.each { it ->
            eSwitch = it.currentValue("switch")
            if(eSwitch == "on") { state.eSwitch = true }
        }
    }
}

def setDefaults(){
	if(logEnable == null){logEnable = false}
}

def getImage(type) {					// Modified from @Stephack Code
    def loc = "<img src=https://raw.githubusercontent.com/bptworld/Hubitat/master/resources/images/"
    if(type == "Blank") return "${loc}blank.png height=40 width=5}>"
    if(type == "checkMarkGreen") return "${loc}checkMarkGreen2.png height=30 width=30>"
    if(type == "optionsGreen") return "${loc}options-green.png height=30 width=30>"
    if(type == "optionsRed") return "${loc}options-red.png height=30 width=30>"
    if(type == "instructions") return "${loc}instructions.png height=30 width=30>"
    if(type == "logo") return "${loc}logo.png height=60>"
}

def getFormat(type, myText="") {			// Modified from @Stephack Code   
	if(type == "header-green") return "<div style='color:#ffffff;font-weight: bold;background-color:#81BC00;border: 1px solid;box-shadow: 2px 3px #A9A9A9'>${myText}</div>"
    if(type == "line") return "<hr style='background-color:#1A77C9; height: 1px; border: 0;'>"
    if(type == "title") return "<h2 style='color:#1A77C9;font-weight: bold'>${myText}</h2>"
}

def display() {
    setVersion()
    getHeaderAndFooter()
    theName = app.label
    if(theName == null || theName == "") theName = "New Child App"
    section (getFormat("title", "${getImage("logo")}" + " ${state.name} - ${theName}")) {
        paragraph "${state.headerMessage}"
		paragraph getFormat("line")
	}
}

def display2() {
	section() {
		paragraph getFormat("line")
		paragraph "<div style='color:#1A77C9;text-align:center;font-size:20px;font-weight:bold'>${state.name} - ${state.version}</div>"
        paragraph "${state.footerMessage}"
	}       
}

def getHeaderAndFooter() {
    timeSinceNewHeaders()   
    if(state.totalHours > 4) {
        if(logEnable) log.debug "In getHeaderAndFooter (${state.version})"
        def params = [
            uri: "https://raw.githubusercontent.com/bptworld/Hubitat/master/info.json",
            requestContentType: "application/json",
            contentType: "application/json",
            timeout: 30
        ]

        try {
            def result = null
            httpGet(params) { resp ->
                state.headerMessage = resp.data.headerMessage
                state.footerMessage = resp.data.footerMessage
            }
        }
        catch (e) { }
    }
    if(state.headerMessage == null) state.headerMessage = "<div style='color:#1A77C9'><a href='https://github.com/bptworld/Hubitat' target='_blank'>BPTWorld Apps and Drivers</a></div>"
    if(state.footerMessage == null) state.footerMessage = "<div style='color:#1A77C9;text-align:center'>BPTWorld Apps and Drivers<br><a href='https://github.com/bptworld/Hubitat' target='_blank'>Donations are never necessary but always appreciated!</a><br><a href='https://paypal.me/bptworld' target='_blank'><b>Paypal</b></a></div>"
}

def timeSinceNewHeaders() { 
    if(state.previous == null) { 
        prev = new Date()
    } else {
        SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ")
        prev = dateFormat.parse("${state.previous}".replace("+00:00","+0000"))
    }
    def now = new Date()
    use(TimeCategory) {       
        state.dur = now - prev
        state.days = state.dur.days
        state.hours = state.dur.hours
        state.totalHours = (state.days * 24) + state.hours
    }
    state.previous = now
    //if(logEnable) log.warn "In checkHoursSince - totalHours: ${state.totalHours}"
}
