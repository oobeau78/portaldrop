package main

import (
	"bytes"
	"errors"
	"fmt"
)

// Pure-Go offline ISO/IEC 18004 Byte-Mode (ECC Level L) QR Code -> SVG encoder.
// Zero third-party servers or external dependencies: private pairing keys never leave localhost.

type qrVersionSpec struct {
	version  int
	totalDCW int
	ecCW     int
	g1Blocks int
	g1DataCW int
	g2Blocks int
	g2DataCW int
	aligns   []int
}

var qrVersionsL = []qrVersionSpec{
	{1, 19, 7, 1, 19, 0, 0, nil},
	{2, 34, 10, 1, 34, 0, 0, []int{6, 18}},
	{3, 55, 15, 1, 55, 0, 0, []int{6, 22}},
	{4, 80, 20, 1, 80, 0, 0, []int{6, 26}},
	{5, 108, 26, 1, 108, 0, 0, []int{6, 30}},
	{6, 136, 18, 2, 68, 0, 0, []int{6, 34}},
	{7, 156, 20, 2, 78, 0, 0, []int{6, 22, 38}},
	{8, 194, 24, 2, 97, 0, 0, []int{6, 24, 42}},
	{9, 232, 30, 2, 116, 0, 0, []int{6, 26, 46}},
	{10, 274, 18, 2, 68, 2, 69, []int{6, 28, 50}},
	{11, 324, 20, 4, 81, 0, 0, []int{6, 30, 54}},
	{12, 370, 24, 2, 92, 2, 93, []int{6, 32, 58}},
	{13, 428, 26, 4, 107, 0, 0, []int{6, 34, 62}},
	{14, 461, 30, 3, 115, 1, 116, []int{6, 26, 46, 66}},
	{15, 523, 22, 5, 87, 1, 88, []int{6, 26, 48, 70}},
	{16, 589, 24, 5, 98, 1, 99, []int{6, 26, 50, 74}},
}

func gfMul(x, y byte) byte {
	var r int
	xi, yi := int(x), int(y)
	for i := 7; i >= 0; i-- {
		r = (r << 1) ^ ((r >> 7) * 0x11D)
		r ^= ((yi >> i) & 1) * xi
	}
	return byte(r)
}

func rsGenPoly(degree int) []byte {
	res := []byte{1}
	root := byte(1)
	for d := 0; d < degree; d++ {
		nxt := make([]byte, len(res)+1)
		for i, c := range res {
			nxt[i] ^= c
			nxt[i+1] ^= gfMul(c, root)
		}
		res = nxt
		root = gfMul(root, 0x02)
	}
	return res[1:]
}

func rsRemainder(data []byte, degree int) []byte {
	gen := rsGenPoly(degree)
	rem := make([]byte, degree)
	for _, b := range data {
		factor := b ^ rem[0]
		copy(rem, rem[1:])
		rem[degree-1] = 0
		for i, g := range gen {
			rem[i] ^= gfMul(g, factor)
		}
	}
	return rem
}

func absInt(v int) int {
	if v < 0 {
		return -v
	}
	return v
}

func maxInt(a, b int) int {
	if a > b {
		return a
	}
	return b
}

func encodeQRMatrix(payload []byte) ([][]bool, error) {
	var spec *qrVersionSpec
	for i := range qrVersionsL {
		s := &qrVersionsL[i]
		overhead := 2
		if s.version >= 10 {
			overhead = 3
		}
		if len(payload) <= s.totalDCW-overhead {
			spec = s
			break
		}
	}
	if spec == nil {
		return nil, errors.New("qr payload exceeds capacity")
	}

	bits := make([]byte, 0, spec.totalDCW*8)
	appendBits := func(val int, length int) {
		for i := length - 1; i >= 0; i-- {
			bits = append(bits, byte((val>>i)&1))
		}
	}

	appendBits(0b0100, 4) // Byte mode
	countBits := 8
	if spec.version >= 10 {
		countBits = 16
	}
	appendBits(len(payload), countBits)
	for _, b := range payload {
		appendBits(int(b), 8)
	}
	capBits := spec.totalDCW * 8
	term := 4
	if capBits-len(bits) < term {
		term = capBits - len(bits)
	}
	appendBits(0, term)
	for len(bits)%8 != 0 {
		bits = append(bits, 0)
	}

	dataCW := make([]byte, 0, spec.totalDCW)
	for i := 0; i < len(bits); i += 8 {
		var v byte
		for j := 0; j < 8; j++ {
			v = (v << 1) | bits[i+j]
		}
		dataCW = append(dataCW, v)
	}
	pads := [2]byte{0xEC, 0x11}
	for idx := 0; len(dataCW) < spec.totalDCW; idx++ {
		dataCW = append(dataCW, pads[idx%2])
	}

	totalBlocks := spec.g1Blocks + spec.g2Blocks
	blocksData := make([][]byte, 0, totalBlocks)
	blocksECC := make([][]byte, 0, totalBlocks)
	pos := 0
	for i := 0; i < spec.g1Blocks; i++ {
		blk := dataCW[pos : pos+spec.g1DataCW]
		pos += spec.g1DataCW
		blocksData = append(blocksData, blk)
		blocksECC = append(blocksECC, rsRemainder(blk, spec.ecCW))
	}
	for i := 0; i < spec.g2Blocks; i++ {
		blk := dataCW[pos : pos+spec.g2DataCW]
		pos += spec.g2DataCW
		blocksData = append(blocksData, blk)
		blocksECC = append(blocksECC, rsRemainder(blk, spec.ecCW))
	}

	finalCW := make([]byte, 0, spec.totalDCW+totalBlocks*spec.ecCW)
	maxD := maxInt(spec.g1DataCW, spec.g2DataCW)
	for i := 0; i < maxD; i++ {
		for _, blk := range blocksData {
			if i < len(blk) {
				finalCW = append(finalCW, blk[i])
			}
		}
	}
	for i := 0; i < spec.ecCW; i++ {
		for _, blk := range blocksECC {
			finalCW = append(finalCW, blk[i])
		}
	}

	size := spec.version*4 + 17
	modules := make([][]bool, size)
	isFunc := make([][]bool, size)
	for y := 0; y < size; y++ {
		modules[y] = make([]bool, size)
		isFunc[y] = make([]bool, size)
	}

	setFunc := func(x, y int, dark bool) {
		modules[y][x] = dark
		isFunc[y][x] = true
	}

	drawFinder := func(cx, cy int) {
		for dy := -4; dy <= 4; dy++ {
			for dx := -4; dx <= 4; dx++ {
				xx, yy := cx+dx, cy+dy
				if xx >= 0 && xx < size && yy >= 0 && yy < size {
					dist := maxInt(absInt(dx), absInt(dy))
					setFunc(xx, yy, dist != 2 && dist != 4)
				}
			}
		}
	}

	drawFinder(3, 3)
	drawFinder(size-4, 3)
	drawFinder(3, size-4)

	for i := 0; i < size; i++ {
		if !isFunc[6][i] {
			setFunc(i, 6, i%2 == 0)
		}
		if !isFunc[i][6] {
			setFunc(6, i, i%2 == 0)
		}
	}

	for _, ay := range spec.aligns {
		for _, ax := range spec.aligns {
			if (ax == 6 && ay == 6) || (ax == 6 && ay == size-7) || (ax == size-7 && ay == 6) {
				continue
			}
			for dy := -2; dy <= 2; dy++ {
				for dx := -2; dx <= 2; dx++ {
					setFunc(ax+dx, ay+dy, maxInt(absInt(dx), absInt(dy)) != 1)
				}
			}
		}
	}

	for i := 0; i < 9; i++ {
		if i != 6 {
			setFunc(8, i, false)
			setFunc(i, 8, false)
		}
	}
	for i := 0; i < 8; i++ {
		setFunc(size-1-i, 8, false)
		setFunc(8, size-1-i, false)
	}
	setFunc(8, size-8, true)

	if spec.version >= 7 {
		rem := spec.version
		for i := 0; i < 12; i++ {
			rem = (rem << 1) ^ ((rem >> 11) * 0x1F25)
		}
		vbits := (spec.version << 12) | rem
		for i := 0; i < 18; i++ {
			bit := ((vbits >> i) & 1) != 0
			a := size - 11 + (i % 3)
			b := i / 3
			setFunc(a, b, bit)
			setFunc(b, a, bit)
		}
	}

	allBits := make([]byte, 0, len(finalCW)*8)
	for _, cw := range finalCW {
		for i := 7; i >= 0; i-- {
			allBits = append(allBits, (cw>>i)&1)
		}
	}

	bitIdx := 0
	for right := size - 1; right >= 1; right -= 2 {
		if right == 6 {
			right = 5
		}
		for vert := 0; vert < size; vert++ {
			for j := 0; j < 2; j++ {
				x := right - j
				upward := ((right + 1) & 2) == 0
				y := vert
				if upward {
					y = size - 1 - vert
				}
				if !isFunc[y][x] && bitIdx < len(allBits) {
					modules[y][x] = allBits[bitIdx] == 1
					bitIdx++
				}
			}
		}
	}

	for y := 0; y < size; y++ {
		for x := 0; x < size; x++ {
			if !isFunc[y][x] && (x+y)%2 == 0 {
				modules[y][x] = !modules[y][x]
			}
		}
	}

	fdata := (0b01 << 3) | 0 // ECC L (01) + Mask 0 (000)
	rem := fdata
	for i := 0; i < 10; i++ {
		rem = (rem << 1) ^ ((rem >> 9) * 0x537)
	}
	fbits := ((fdata << 10) | rem) ^ 0x5412
	fbit := func(i int) bool { return ((fbits >> i) & 1) != 0 }

	for i := 0; i < 6; i++ {
		setFunc(8, i, fbit(i))
	}
	setFunc(8, 7, fbit(6))
	setFunc(8, 8, fbit(7))
	setFunc(7, 8, fbit(8))
	for i := 9; i < 15; i++ {
		setFunc(14-i, 8, fbit(i))
	}
	for i := 0; i < 8; i++ {
		setFunc(size-1-i, 8, fbit(i))
	}
	for i := 8; i < 15; i++ {
		setFunc(8, size-15+i, fbit(i))
	}
	setFunc(8, size-8, true)

	return modules, nil
}

func renderQRSVG(payload []byte, displayPx int) (string, error) {
	matrix, err := encodeQRMatrix(payload)
	if err != nil {
		return "", err
	}
	size := len(matrix)
	const border = 4
	viewSize := size + border*2

	var buf bytes.Buffer
	fmt.Fprintf(&buf, `<svg xmlns="http://www.w3.org/2000/svg" width="%d" height="%d" viewBox="0 0 %d %d" shape-rendering="crispEdges" role="img" aria-label="PortalDrop Pairing QR Code">`, displayPx, displayPx, viewSize, viewSize)
	fmt.Fprintf(&buf, `<rect width="100%%" height="100%%" fill="#FFFFFF"/>`)
	buf.WriteString(`<path fill="#111621" d="`)
	for y := 0; y < size; y++ {
		for x := 0; x < size; x++ {
			if matrix[y][x] {
				fmt.Fprintf(&buf, "M%d,%dh1v1h-1z", x+border, y+border)
			}
		}
	}
	buf.WriteString(`"/></svg>`)
	return buf.String(), nil
}
