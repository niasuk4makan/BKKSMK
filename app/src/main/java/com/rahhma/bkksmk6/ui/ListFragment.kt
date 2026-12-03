package com.rahhma.bkksmk6.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.rahhma.bkksmk6.R
import com.rahhma.bkksmk6.data.Berita
import com.rahhma.bkksmk6.data.Lowongan
import com.rahhma.bkksmk6.data.Perusahaan
import java.util.Locale

abstract class ListFragment<T> : Fragment(R.layout.fragment_list) {

    abstract val vm: PagedViewModel<T>
    abstract fun createAdapter(): ListAdapter<T, *>

    @get:StringRes
    abstract val searchHint: Int
    open val tipeFilter: List<String> = emptyList()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val searchLayout = view.findViewById<TextInputLayout>(R.id.searchLayout)
        val etSearch = view.findViewById<TextInputEditText>(R.id.etSearch)
        val filterScroll = view.findViewById<HorizontalScrollView>(R.id.filterScroll)
        val chipGroup = view.findViewById<ChipGroup>(R.id.chipGroup)
        val swipe = view.findViewById<SwipeRefreshLayout>(R.id.swipe)
        val recycler = view.findViewById<RecyclerView>(R.id.recycler)
        val stateView = view.findViewById<View>(R.id.stateView)
        val tvState = view.findViewById<TextView>(R.id.tvState)
        val btnRetry = view.findViewById<Button>(R.id.btnRetry)
        val progressMore = view.findViewById<LinearProgressIndicator>(R.id.progressMore)

        val adapter = createAdapter()

        recycler.layoutManager = LinearLayoutManager(requireContext())
        recycler.adapter = adapter

        searchLayout.hint = getString(searchHint)
        etSearch.setText(vm.query)
        etSearch.setOnEditorActionListener { v, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                vm.query = v.text?.toString()
                vm.refresh(clear = true)
                val imm = requireContext().getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.hideSoftInputFromWindow(v.windowToken, 0)
                true
            } else false
        }
        etSearch.doAfterTextChanged { text ->
            if (text.isNullOrEmpty() && !vm.query.isNullOrEmpty()) {
                vm.query = null
                vm.refresh(clear = true)
            }
        }

        if (tipeFilter.isNotEmpty()) {
            filterScroll.isVisible = true
            tipeFilter.forEachIndexed { index, nama ->
                val chip = layoutInflater.inflate(R.layout.item_chip, chipGroup, false) as Chip
                chip.id = View.generateViewId()
                chip.text = nama
                chipGroup.addView(chip)
                val aktif = if (vm.type == null) index == 0 else vm.type == nama
                if (aktif) chipGroup.check(chip.id)
            }
            chipGroup.setOnCheckedStateChangeListener { group, ids ->
                val id = ids.firstOrNull() ?: return@setOnCheckedStateChangeListener
                val nama = group.findViewById<Chip>(id).text.toString()
                val baru = if (nama == tipeFilter.first()) null else nama
                if (baru != vm.type) {
                    vm.type = baru
                    vm.refresh(clear = true)
                }
            }
        }

        swipe.setColorSchemeResources(R.color.bkk_blue, R.color.bkk_orange)
        swipe.setOnRefreshListener { vm.refresh() }
        swipe.setOnChildScrollUpCallback { _, _ -> recycler.canScrollVertically(-1) }
        btnRetry.setOnClickListener { vm.refresh() }

        recycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy <= 0) return
                val lm = rv.layoutManager as LinearLayoutManager
                if (lm.findLastVisibleItemPosition() >= lm.itemCount - 3) vm.loadMore()
            }
        })

        fun render() {
            val kosong = vm.items.value.isNullOrEmpty()
            val memuat = vm.loading.value == true || vm.loadingMore.value == true
            val error = vm.error.value
            stateView.isVisible = kosong && !memuat
            tvState.text = error ?: getString(R.string.data_kosong)
            btnRetry.isVisible = error != null
        }

        vm.loadInitial()

        vm.items.observe(viewLifecycleOwner) {
            adapter.submitList(it)
            render()
        }
        vm.loading.observe(viewLifecycleOwner) {
            swipe.isRefreshing = it
            render()
        }
        vm.loadingMore.observe(viewLifecycleOwner) {
            progressMore.isVisible = it
            render()
        }
        vm.error.observe(viewLifecycleOwner) { pesan ->
            render()
            if (pesan != null && !vm.items.value.isNullOrEmpty()) {
                Toast.makeText(requireContext(), pesan, Toast.LENGTH_SHORT).show()
                vm.clearError()
            }
        }
    }
}

class JobsFragment : ListFragment<Lowongan>() {
    override val vm: JobsViewModel by viewModels()
    override val searchHint = R.string.cari_lowongan
    override val tipeFilter = listOf("Semua", "Penuh Waktu", "Kontrak", "Magang", "Paruh Waktu")
    override fun createAdapter() = LowonganAdapter {
        DetailActivity.open(requireContext(), DetailActivity.TYPE_JOB, it.id)
    }

    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private var etLocation: TextInputEditText? = null
    private var btnResetLocation: MaterialButton? = null
    private var tvLocationStatus: TextView? = null

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val granted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            dapatkanLokasiPengguna()
        } else {
            tvLocationStatus?.text = getString(R.string.izin_lokasi_ditolak)
            tvLocationStatus?.isVisible = true
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(requireActivity())

        val locationContainer = view.findViewById<LinearLayout>(R.id.locationContainer)
        etLocation = view.findViewById(R.id.etLocation)
        val btnMyLocation = view.findViewById<MaterialButton>(R.id.btnMyLocation)
        btnResetLocation = view.findViewById(R.id.btnResetLocation)
        tvLocationStatus = view.findViewById(R.id.tvLocationStatus)

        locationContainer.isVisible = true

        etLocation?.setText(vm.locationQuery)
        btnResetLocation?.isVisible = !vm.locationQuery.isNullOrEmpty()

        etLocation?.setOnEditorActionListener { v, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                terapkanFilterLokasi(v.text?.toString())
                val imm = requireContext().getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.hideSoftInputFromWindow(v.windowToken, 0)
                true
            } else false
        }

        etLocation?.doAfterTextChanged { text ->
            val queryText = text?.toString()?.trim()
            if (queryText.isNullOrEmpty() && !vm.locationQuery.isNullOrEmpty()) {
                vm.locationQuery = null
                btnResetLocation?.isVisible = false
                tvLocationStatus?.isVisible = false
                vm.refresh(clear = true)
            } else if (!queryText.isNullOrEmpty() && queryText != vm.locationQuery) {
                btnResetLocation?.isVisible = true
            }
        }

        btnMyLocation?.setOnClickListener {
            mintaAtauDapatkanLokasi()
        }

        btnResetLocation?.setOnClickListener {
            etLocation?.setText("")
            vm.locationQuery = null
            btnResetLocation?.isVisible = false
            tvLocationStatus?.isVisible = false
            vm.refresh(clear = true)
        }
    }

    private fun mintaAtauDapatkanLokasi() {
        val fineGranted = ContextCompat.checkSelfPermission(
            requireContext(), Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            requireContext(), Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (fineGranted || coarseGranted) {
            dapatkanLokasiPengguna()
        } else {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    private fun terapkanFilterLokasi(lokasi: String?) {
        val clean = lokasi?.trim()?.takeIf { it.isNotEmpty() }
        vm.locationQuery = clean
        btnResetLocation?.isVisible = clean != null
        if (clean != null) {
            tvLocationStatus?.text = getString(R.string.lokasi_aktif, clean)
            tvLocationStatus?.isVisible = true
        } else {
            tvLocationStatus?.isVisible = false
        }
        vm.refresh(clear = true)
    }

    private fun dapatkanLokasiPengguna() {
        val fineGranted = ContextCompat.checkSelfPermission(
            requireContext(), Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            requireContext(), Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (!fineGranted && !coarseGranted) return

        try {
            fusedLocationClient.lastLocation.addOnSuccessListener { loc: Location? ->
                if (loc != null) {
                    konversiLokasiKeNamaKota(loc.latitude, loc.longitude)
                } else {
                    fusedLocationClient.getCurrentLocation(
                        com.google.android.gms.location.Priority.PRIORITY_BALANCED_POWER_ACCURACY,
                        null
                    ).addOnSuccessListener { currentLoc: Location? ->
                        if (currentLoc != null) {
                            konversiLokasiKeNamaKota(currentLoc.latitude, currentLoc.longitude)
                        } else {
                            tvLocationStatus?.text = getString(R.string.gps_tidak_aktif)
                            tvLocationStatus?.isVisible = true
                        }
                    }.addOnFailureListener {
                        tvLocationStatus?.text = getString(R.string.gps_tidak_aktif)
                        tvLocationStatus?.isVisible = true
                    }
                }
            }.addOnFailureListener {
                tvLocationStatus?.text = getString(R.string.gps_tidak_aktif)
                tvLocationStatus?.isVisible = true
            }
        } catch (e: SecurityException) {
            tvLocationStatus?.text = getString(R.string.izin_lokasi_ditolak)
            tvLocationStatus?.isVisible = true
        }
    }

    private fun konversiLokasiKeNamaKota(lat: Double, lng: Double) {
        try {
            val geocoder = Geocoder(requireContext(), Locale.forLanguageTag("id-ID"))
            @Suppress("DEPRECATION")
            val addresses = geocoder.getFromLocation(lat, lng, 1)
            val addr = addresses?.firstOrNull()
            val namaKota = addr?.subAdminArea?.replace("Kota ", "")?.replace("Kabupaten ", "")
                ?: addr?.locality
                ?: addr?.adminArea
            if (!namaKota.isNullOrBlank()) {
                etLocation?.setText(namaKota)
                terapkanFilterLokasi(namaKota)
            } else {
                tvLocationStatus?.text = getString(R.string.gps_tidak_aktif)
                tvLocationStatus?.isVisible = true
            }
        } catch (e: Exception) {
            tvLocationStatus?.text = getString(R.string.gps_tidak_aktif)
            tvLocationStatus?.isVisible = true
        }
    }
}

class NewsFragment : ListFragment<Berita>() {
    override val vm by viewModels<NewsViewModel>()
    override val searchHint = R.string.cari_berita
    override fun createAdapter() = BeritaAdapter {
        DetailActivity.open(requireContext(), DetailActivity.TYPE_NEWS, it.id)
    }
}

class CompaniesFragment : ListFragment<Perusahaan>() {
    override val vm by viewModels<CompaniesViewModel>()
    override val searchHint = R.string.cari_perusahaan
    override fun createAdapter() = PerusahaanAdapter {
        DetailActivity.open(requireContext(), DetailActivity.TYPE_COMPANY, it.id)
    }
}
