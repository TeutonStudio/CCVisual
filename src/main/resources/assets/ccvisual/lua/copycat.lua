-- Portable constructors for Copycat Architect form schema 3 and building schema 2.
-- Values are immutable trees; serialization assigns fresh graph IDs without mutating inputs.
local __ccvisual_copycat = (function()
    local arrayMarker = {}
    local function array(t) return setmetatable(t or {}, arrayMarker) end
    local function copy(t)
        local result = {}
        for k, v in pairs(t) do result[k] = v end
        return result
    end
    local function node(tag, kind, fields)
        fields = fields or {}
        fields._ccvisual, fields.kind = tag, kind
        return fields
    end
    local function point(x, y, z) return {x = x, y = y, z = z} end
    local function json(value)
        local active = {}
        local function encode(v)
            if type(v) == "string" then
                return '"' .. v:gsub('[%z\1-\31\\"]', function(c)
                    if c == '"' then return '\\"' end
                    if c == '\\' then return '\\\\' end
                    return string.format("\\u%04x", string.byte(c))
                end) .. '"'
            end
            if type(v) == "number" or type(v) == "boolean" then return tostring(v) end
            if type(v) ~= "table" then error("JSON: unsupported value", 0) end
            if active[v] then error("JSON: cyclic value", 0) end
            active[v] = true
            local parts, result = {}, nil
            if getmetatable(v) == arrayMarker then
                for i = 1, #v do parts[i] = encode(v[i]) end
                result = "[" .. table.concat(parts, ",") .. "]"
            else
                local keys = {}
                for key in pairs(v) do keys[#keys + 1] = key end
                table.sort(keys)
                for _, key in ipairs(keys) do parts[#parts + 1] = encode(tostring(key)) .. ":" .. encode(v[key]) end
                result = "{" .. table.concat(parts, ",") .. "}"
            end
            active[v] = nil
            return result
        end
        return encode(value)
    end

    return function(op, p, context)
        local function fail(message) error(context .. ": " .. message, 0) end
        local function integer(value, title, lo, hi)
            if type(value) ~= "number" or value ~= value or value == math.huge or value == -math.huge or
                value % 1 ~= 0 or value < lo or value > hi then
                fail(title .. ": Ganzzahl von " .. lo .. " bis " .. hi .. " erwartet")
            end
            return value
        end
        local function int(key, lo, hi) return integer(p[key], key, lo, hi) end
        local function text(key, max)
            local value = p[key]
            if type(value) ~= "string" or #value > (max or 256) then fail(key .. ": Text erwartet oder zu lang") end
            return value
        end
        local function identifier(key)
            local value = text(key, 32)
            if not value:match("^[%w_-]+$") then fail(key .. ": gültige ID erwartet") end
            return value
        end
        local function choice(key, choices)
            local value = text(key)
            for _, allowed in ipairs(choices) do if value == allowed then return value end end
            fail(key .. ": ungültige Auswahl " .. value)
        end
        local function typed(value, tag, title, optional)
            if value == nil and optional then return nil end
            if type(value) ~= "table" or value._ccvisual ~= tag then fail(title .. ": " .. tag .. " erwartet") end
            return value
        end
        local function input(key, tag, optional) return typed(p[key], tag, key, optional) end
        local function dimensions(length, height, depth)
            if length > 128 or height > 128 or depth > 128 or length * height * depth > 262144 then
                fail("Segment überschreitet 128 Blöcke pro Achse oder 262144 Zellen")
            end
            return {length, height, depth}
        end
        local function pattern(inputs, axis)
            local size = {0, 0, 0}
            local along = axis == "horizontal" and 1 or axis == "vertical" and 2 or 3
            for _, value in ipairs(inputs) do
                local d = value._dimensions
                for i = 1, 3 do
                    if i == along then size[i] = size[i] + d[i]
                    elseif size[i] ~= 0 and size[i] ~= d[i] then fail("Segmentmaße quer zur Reihung müssen übereinstimmen")
                    else size[i] = d[i] end
                end
            end
            return node("segment", "PATTERN", {inputs = inputs, patternAxis = axis, assembly = true,
                _dimensions = dimensions(size[1], size[2], size[3])})
        end
        local function plate(tag, kind, source)
            return node(tag, kind, {inputs = source and {source} or {}, block = source and "" or "minecraft:air", thickness = 1})
        end

        if op == "integer" then return int("value", -2147483648, 2147483647) end
        if op == "to_integer" then
            local value = p.value
            if type(value) ~= "number" or value ~= value or value == math.huge or value == -math.huge then fail("endliche Zahl erwartet") end
            local rounding = choice("rounding", {"floor", "ceil", "round", "truncate"})
            if rounding == "floor" then value = math.floor(value)
            elseif rounding == "ceil" then value = math.ceil(value)
            elseif rounding == "round" then value = value < 0 and math.ceil(value - 0.5) or math.floor(value + 0.5)
            else value = value < 0 and math.ceil(value) or math.floor(value) end
            return integer(value, "Ergebnis", -2147483648, 2147483647)
        end
        if op == "copycat.source" then
            if type(p.top) ~= "boolean" then fail("top: Wahrheitswert erwartet") end
            return node("shape", "INPUT", {part = {
                source = text("source"), size = int("size", 1, 16), turn = int("turn", 0, 3), top = p.top,
                offset = point(int("offsetX", -16, 16), int("offsetY", -16, 16), int("offsetZ", -16, 16)),
                tilt = 0, spin = 0, discCut = 0, group = identifier("group"), cutMask = "", recipeSource = ""
            }})
        end
        local booleanKinds = {["copycat.union"] = "UNION", ["copycat.intersection"] = "INTERSECTION",
            ["copycat.difference"] = "DIFFERENCE", ["copycat.xor"] = "SYMMETRIC_DIFFERENCE"}
        if booleanKinds[op] then return node("shape", booleanKinds[op], {inputs = {input("a", "shape"), input("b", "shape")}}) end
        if op == "copycat.rotation" then
            return node("rotation", "ROTATION", {rotationAxis = choice("axis", {"X", "Y", "Z", "NORMAL"}), quarterTurns = int("turns", 0, 3)})
        end
        if op == "copycat.rotate" then
            return node("shape", "ROTATE", {inputs = {input("shape", "shape"), input("rotation", "rotation")}})
        end
        if op == "copycat.form" then
            local shape = input("shape", "shape")
            local nodes, groups, seen, signatures, groupIds, leaves, active = array(), array(), {}, {}, {}, 0, {}
            local function visit(value, depth)
                if seen[value] then return seen[value] end
                if active[value] or (depth or 0) > 64 then fail("Formzyklus oder mehr als 64 verschachtelte Knoten") end
                active[value] = true
                local n = {kind = value.kind, inputs = array()}
                if value.kind == "INPUT" then n.part = value.part end
                if value.kind == "ROTATION" then n.rotationAxis, n.quarterTurns = value.rotationAxis, value.quarterTurns end
                for _, child in ipairs(value.inputs or {}) do n.inputs[#n.inputs + 1] = visit(child, (depth or 0) + 1) end
                active[value] = nil
                -- Reused expression wires may construct equivalent tables independently.
                -- Deduplicate their exported content, preserving modular sharing and node limits.
                local signature = json(n)
                if signatures[signature] then seen[value] = signatures[signature]; return seen[value] end
                if #nodes >= 63 then fail("Form überschreitet 64 Knoten einschließlich Ausgabe") end
                if value.kind == "INPUT" then
                    leaves = leaves + 1
                    if leaves > 32 then fail("Form überschreitet 32 Quellen") end
                    local group = n.part.group
                    if not groupIds[group] then
                        if #groups >= 8 then fail("Form überschreitet acht Materialgruppen") end
                        groups[#groups + 1] = {id = group, name = group, role = "surface", priority = #groups}
                        groupIds[group] = true
                    end
                end
                n.id, n.x, n.y = "f" .. (#nodes + 1), 0, #nodes * 50
                seen[value], signatures[signature], nodes[#nodes + 1] = n.id, n.id, n
                return n.id
            end
            local result = visit(shape)
            nodes[#nodes + 1] = {id = "result", kind = "OUTPUT", inputs = array({result}), x = 400, y = 0}
            return {_ccvisual = "form", document = {schema = 3, id = identifier("id"), version = int("version", 1, 2147483647),
                name = text("name", 64), parts = array(), groups = groups, graph = {schema = 2, nodes = nodes}}}
        end
        if op == "copycat.form_json" then return json(input("form", "form").document) end
        if op == "building.copycat" then
            return node("copycat", "COPYCAT", {form = text("form"), role = identifier("role"), block = text("block"),
                rotationAxis = choice("axis", {"X", "Y", "Z"}), quarterTurns = int("turns", 0, 3)})
        end
        if op == "building.area" then
            local w, d, x, z = int("width", 1, 32), int("depth", 1, 32), int("x", -32, 31), int("z", -32, 31)
            local coords = array()
            for zz = z, z + d - 1 do for xx = x, x + w - 1 do coords[#coords + 1] = point(xx, 0, zz) end end
            return node("area", "AREA", {coordinates = coords, _rect = {x = x, z = z, width = w, length = d}})
        end
        if op == "building.segment_layout" then
            local area, depth = input("area", "area"), int("depth", 1, 128)
            return node("segment_layout", "SEGMENT_LAYOUT", {geometry = area, depth = depth,
                _dimensions = dimensions(area._rect.width, area._rect.length, depth)})
        end
        if op == "building.room_geometry" then
            local area = input("area", "area")
            return node("room_geometry", "ROOM_GEOMETRY", {geometry = area, height = int("height", 1, 16), _rect = area._rect})
        end
        if op == "building.segment" then
            local d = dimensions(int("length", 1, 128), int("height", 1, 16), int("depth", 1, 128))
            return node("segment", "SEGMENT", {inputs = {input("copycat", "copycat")}, module = "",
                length = d[1], height = d[2], depth = d[3], _dimensions = d})
        end
        if op == "building.segment_from_layout" then
            local layout = input("layout", "segment_layout")
            return node("segment", "SEGMENT", {inputs = {input("copycat", "copycat")}, module = "", assembly = true,
                layout = layout, _dimensions = layout._dimensions})
        end
        if op == "building.repeat_segment" then
            local segment, count = input("segment", "segment"), int("count", 1, 128)
            local axis = choice("axis", {"horizontal", "vertical", "depth"})
            if count == 1 then return segment end
            local list = {}
            for i = 1, count do list[i] = segment end
            -- Each PATTERN has 2–16 inputs, even for 17–128 repetitions.
            while #list > 16 do
                local nextList = {}
                for i = 1, #list, 16 do
                    local chunk = {}
                    for j = i, math.min(i + 15, #list) do chunk[#chunk + 1] = list[j] end
                    nextList[#nextList + 1] = #chunk == 1 and chunk[1] or pattern(chunk, axis)
                end
                list = nextList
            end
            return pattern(list, axis)
        end
        if op == "building.join_segments" then
            return pattern({input("a", "segment"), input("b", "segment")}, choice("axis", {"horizontal", "vertical", "depth"}))
        end
        if op == "building.floor" or op == "building.ceiling" then
            local floor = op == "building.floor"
            local value = plate(floor and "floor" or "ceiling", floor and "FLOOR" or "CEILING", input("copycat", "copycat"))
            value.thickness = int("thickness", 1, 4)
            return value
        end
        if op == "building.room" then
            local geometry = input("geometry", "room_geometry")
            local r, h = geometry._rect, geometry.height
            local walls = {}
            local keys = {"0:" .. r.x .. ":" .. r.z, "1:" .. (r.x + r.width - 1) .. ":" .. r.z,
                "2:" .. (r.x + r.width - 1) .. ":" .. (r.z + r.length - 1), "3:" .. r.x .. ":" .. (r.z + r.length - 1)}
            for i, side in ipairs({"north", "east", "south", "west"}) do
                local wall = input(side, "segment")
                local length = i % 2 == 1 and r.width or r.length
                if wall._dimensions[1] ~= length or wall._dimensions[2] ~= h then
                    fail(side .. ": Wand benötigt Länge " .. length .. " und Höhe " .. h)
                end
                walls[keys[i]] = wall
            end
            return node("room", "ROOM", {assembly = true, geometry = geometry, walls = walls,
                floor = input("floor", "floor", true) or plate("floor", "FLOOR"),
                ceiling = input("ceiling", "ceiling", true) or plate("ceiling", "CEILING"), corner = input("corner", "copycat", true)})
        end
        if op == "building.storey" then
            return node("storey", "STOREY", {inputs = {input("room", "room")},
                offsets = array({point(int("x", -64, 64), 0, int("z", -64, 64))}), storeyMode = "rooms"})
        end
        if op == "building.add_room" then
            local previous, room = input("storey", "storey"), input("room", "room")
            if #previous.inputs >= 16 then fail("Stockwerk überschreitet 16 Räume") end
            local value = copy(previous)
            value.inputs, value.offsets = {}, array()
            for i, source in ipairs(previous.inputs) do value.inputs[i], value.offsets[i] = source, previous.offsets[i] end
            value.inputs[#value.inputs + 1], value.offsets[#value.offsets + 1] = room, point(int("x", -64, 64), 0, int("z", -64, 64))
            return value
        end
        if op == "building.roof_layout" then
            return node("roof_layout", "ROOF_LAYOUT", {roofType = choice("type", {"flat", "gable"}),
                ridge = int("ridge", 0, 1), overhang = int("overhang", 0, 2), thickness = int("thickness", 1, 4)})
        end
        if op == "building.roof" then
            local layout = input("layout", "roof_layout")
            -- Architect currently compiles legacy copycat roofs; explicit segment roofs are pending.
            -- Apply the independently wired settings to that supported representation.
            return node("roof", "ROOF", {inputs = {input("copycat", "copycat")}, role = "roof",
                roofType = layout.roofType, ridge = layout.ridge, overhang = layout.overhang, thickness = layout.thickness})
        end
        if op == "building.building" then
            return node("building", "BUILDING", {levels = {["0"] = input("storey", "storey")}, roof = input("roof", "roof", true),
                name = text("name", 64), _palette = {wall = "minecraft:stone_bricks", roof = "minecraft:deepslate_tiles"}})
        end
        if op == "building.set_level" then
            local value = copy(input("building", "building"))
            value.levels = copy(value.levels)
            value.levels[tostring(int("level", -8, 8))] = input("storey", "storey")
            return value
        end
        if op == "building.material" then
            local value = copy(input("building", "building"))
            value._palette = copy(value._palette)
            value._palette[identifier("role")] = text("block")
            return value
        end
        if op == "building.json" then
            local building = input("building", "building")
            -- The editor requires this standard source, even when every wall is connected.
            local nodes = array({{id = "empty_wall", kind = "SEGMENT", name = "Empty wall", block = "minecraft:air",
                inputs = array(), module = "", length = 1, height = 4, depth = 1}})
            local seen, signatures, active = {}, {}, {}
            local function sortedKeys(t)
                local keys = {}
                for key in pairs(t) do keys[#keys + 1] = key end
                table.sort(keys)
                return keys
            end
            local function visit(value, depth)
                if value == nil then return "" end
                if seen[value] then return seen[value] end
                if active[value] or (depth or 0) > 96 then fail("Gebäudezyklus oder mehr als 96 verschachtelte Knoten") end
                active[value] = true
                local n = {kind = value.kind}
                for _, key in ipairs(sortedKeys(value)) do
                    local field = value[key]
                    if key:sub(1, 1) ~= "_" and key ~= "kind" then
                        if key == "inputs" then
                            n.inputs = array()
                            for i, child in ipairs(field) do n.inputs[i] = visit(child, (depth or 0) + 1) end
                        elseif key == "walls" or key == "levels" then
                            n[key] = {}
                            for _, k in ipairs(sortedKeys(field)) do n[key][k] = visit(field[k], (depth or 0) + 1) end
                        elseif key == "geometry" or key == "layout" or key == "floor" or key == "ceiling" or key == "corner" or key == "roof" then
                            n[key] = visit(field, (depth or 0) + 1)
                        else n[key] = field end
                    end
                end
                active[value] = nil
                local signature = json(n)
                if signatures[signature] then seen[value] = signatures[signature]; return seen[value] end
                if #nodes >= 96 then fail("Gebäude überschreitet 96 Knoten") end
                n.id, n.x, n.y = "b" .. #nodes, (#nodes % 6) * 250, math.floor(#nodes / 6) * 200
                seen[value], signatures[signature], nodes[#nodes + 1] = n.id, n.id, n
                return n.id
            end
            visit(building)
            return json({schema = 2, name = building.name, palette = building._palette, graph = {schema = 1, nodes = nodes}})
        end
        fail("Unbekannte Copycat-Operation " .. tostring(op))
    end
end)()
