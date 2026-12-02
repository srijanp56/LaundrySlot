package com.example.laundryslot.data

import kotlinx.coroutines.flow.Flow

class LaundryRepository(private val dao: LaundryDao) {

    val allMachines: Flow<List<Machine>>   = dao.getAllMachines()
    val availableCount: Flow<Int>          = dao.getAvailableCount()
    val occupiedCount: Flow<Int>           = dao.getOccupiedCount()
    val totalMachineCount: Flow<Int>       = dao.getTotalMachineCount()

    suspend fun updateMachine(machine: Machine) = dao.updateMachine(machine)

    suspend fun ensureMachinesSeeded() {
        if (dao.getMachineCountOnce() == 0) {
            dao.insertAllMachines(LaundryDatabase.defaultMachines())
        }
    }

    val allBookings: Flow<List<Booking>>      = dao.getAllBookings()
    val upcomingBookings: Flow<List<Booking>> = dao.getUpcomingBookings()
    val pastBookings: Flow<List<Booking>>     = dao.getPastBookings()
    val nextUpcomingBooking: Flow<Booking?>   = dao.getNextUpcomingBooking()

    suspend fun insertBooking(booking: Booking): Long = dao.insertBooking(booking)

    suspend fun cancelBooking(bookingId: Int) = dao.cancelBooking(bookingId)

    suspend fun deleteAllBookings() = dao.deleteAllBookings()

    suspend fun markPastBookingsCompleted(today: String) =
        dao.markPastBookingsCompleted(today)

    suspend fun isSlotAvailable(machineId: Int, date: String, timeSlot: String): Boolean {
        val count = dao.countOverlappingBookings(machineId, date, timeSlot)
        return count == 0
    }
}
