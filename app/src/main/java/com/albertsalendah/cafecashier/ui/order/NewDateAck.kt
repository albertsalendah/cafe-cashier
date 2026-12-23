package com.albertsalendah.cafecashier.ui.order

// Q18 part 2: when the open book is from an earlier business date, selling is never blocked, but the first
// sale of each new date asks a quick acknowledgement ("this sale goes into the old book"). The day already
// acknowledged is kept while the app runs; after a restart the first sale asks again.
object NewDateAck {
    @Volatile
    var ackedDay: Long? = null
}
