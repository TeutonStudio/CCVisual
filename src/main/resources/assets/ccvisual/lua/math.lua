-- CCVisual calculator runtime. Numeric arrays use one-based indices.
local function __ccvisual_math(kind, op, n, a, b, context)
    local function fail(message) error(context .. ': ' .. message, 0) end
    local function number(x, input)
        if type(x) ~= 'number' or x ~= x or x == math.huge or x == -math.huge then fail('Eingang ' .. input .. ': endliche Zahl erwartet') end
        return x
    end
    local function vector(x, input)
        if type(x) ~= 'table' or #x ~= n then fail('Eingang ' .. input .. ': Vektor mit Dimension ' .. n .. ' erwartet') end
        for i = 1, n do number(x[i], input .. '[' .. i .. ']') end
    end
    local function matrix(x, input)
        if type(x) ~= 'table' or #x ~= n then fail('Eingang ' .. input .. ': Matrix der Groesse ' .. n .. ' erwartet') end
        for i = 1, n do vector(x[i], input .. '[' .. i .. ']') end
    end
    local function checked(x)
        if type(x) == 'number' then return number(x, 'Ergebnis') end
        for i = 1, #x do checked(x[i]) end
        return x
    end
    if kind == 'number' then
        number(a, 'A')
        if op ~= 'sqrt' then number(b, 'B') end
        if (op == 'divide' or op == 'modulo') and b == 0 then fail('Division oder Modulo durch null') end
        if op == 'sqrt' and a < 0 then fail('Quadratwurzel einer negativen Zahl') end
        local result
        if op == 'add' then result = a + b
        elseif op == 'subtract' then result = a - b
        elseif op == 'multiply' then result = a * b
        elseif op == 'divide' then result = a / b
        elseif op == 'modulo' then result = a % b
        elseif op == 'power' then result = a ^ b
        elseif op == 'sqrt' then result = math.sqrt(a)
        else fail('Unbekannte Zahlenoperation') end
        return checked(result)
    end
    if kind == 'vector' then
        vector(a, 'A')
        if op == 'scale' then number(b, 'Skalar')
        elseif op == 'add' or op == 'subtract' or op == 'dot' or op == 'cross' then vector(b, 'B') end
        local result = {}
        if op == 'length' or op == 'normalize' then
            -- Scaling avoids overflow/underflow in the squared norm.
            local scale = 0
            for i = 1, n do scale = math.max(scale, math.abs(a[i])) end
            local sum = 0
            if scale ~= 0 then for i = 1, n do sum = sum + (a[i] / scale)^2 end end
            local length = scale * math.sqrt(sum)
            if op == 'length' then return checked(length) end
            if scale == 0 then fail('Nullvektor kann nicht normiert werden') end
            for i = 1, n do result[i] = (a[i] / scale) / math.sqrt(sum) end
        elseif op == 'dot' then
            local sum = 0
            for i = 1, n do sum = sum + a[i] * b[i] end
            return checked(sum)
        elseif op == 'cross' then
            if n ~= 3 then fail('Kreuzprodukt benoetigt 3D') end
            result = {a[2]*b[3]-a[3]*b[2], a[3]*b[1]-a[1]*b[3], a[1]*b[2]-a[2]*b[1]}
        elseif op == 'add' or op == 'subtract' or op == 'scale' then
            for i = 1, n do
                if op == 'add' then result[i] = a[i] + b[i]
                elseif op == 'subtract' then result[i] = a[i] - b[i]
                else result[i] = a[i] * b end
            end
        else fail('Unbekannte Vektoroperation') end
        return checked(result)
    end
    matrix(a, 'A')
    if op == 'scale' then number(b, 'Skalar')
    elseif op == 'matvec' then
        if n == 4 then fail('Matrix-Vektor-Produkt benoetigt 2D oder 3D') end
        vector(b, 'B')
    elseif op == 'add' or op == 'subtract' or op == 'matmul' then matrix(b, 'B') end
    local result = {}
    if op == 'determinant' or op == 'inverse' then
        local work, norm = {}, 0
        for i = 1, n do
            work[i], result[i] = {}, {}
            local rowSum = 0
            for j = 1, n do
                work[i][j] = a[i][j]
                rowSum = math.max(rowSum, math.abs(a[i][j]))
                result[i][j] = i == j and 1 or 0
            end
            norm = math.max(norm, rowSum)
        end
        local tolerance = norm * (n * 2.220446049250313e-16)
        local determinant = 1
        for k = 1, n do
            local pivot = k
            for i = k + 1, n do if math.abs(work[i][k]) > math.abs(work[pivot][k]) then pivot = i end end
            if math.abs(work[pivot][k]) <= tolerance then
                fail('Matrix ist numerisch singulaer; ' .. (op == 'inverse' and 'Inverse' or 'Determinante') .. ' kann nicht stabil berechnet werden')
            end
            if pivot ~= k then
                work[k], work[pivot] = work[pivot], work[k]
                result[k], result[pivot] = result[pivot], result[k]
                determinant = -determinant
            end
            local diagonal = work[k][k]
            determinant = determinant * diagonal
            for j = 1, n do work[k][j] = work[k][j] / diagonal; result[k][j] = result[k][j] / diagonal end
            for i = 1, n do if i ~= k then
                local factor = work[i][k]
                for j = 1, n do
                    work[i][j] = work[i][j] - factor * work[k][j]
                    result[i][j] = result[i][j] - factor * result[k][j]
                end
            end end
        end
        if op == 'determinant' then return checked(determinant) end
        return checked(result)
    end
    if op == 'matvec' then
        for i = 1, n do
            local sum = 0
            for j = 1, n do sum = sum + a[i][j] * b[j] end
            result[i] = sum
        end
        return checked(result)
    end
    for i = 1, n do
        result[i] = {}
        for j = 1, n do
            if op == 'add' then result[i][j] = a[i][j] + b[i][j]
            elseif op == 'subtract' then result[i][j] = a[i][j] - b[i][j]
            elseif op == 'scale' then result[i][j] = a[i][j] * b
            elseif op == 'transpose' then result[i][j] = a[j][i]
            elseif op == 'matmul' then
                local sum = 0
                for k = 1, n do sum = sum + a[i][k] * b[k][j] end
                result[i][j] = sum
            else fail('Unbekannte Matrixoperation') end
        end
    end
    return checked(result)
end
